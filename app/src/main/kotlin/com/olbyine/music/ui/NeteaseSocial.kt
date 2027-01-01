@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.olbyine.music.ui

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.luminance

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Add
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.animation.animateContentSize
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.core.spring
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.olbyine.music.MainViewModel
import com.olbyine.music.data.NeteaseCard
import com.olbyine.music.data.NeteaseClient
import com.olbyine.music.data.NeteaseFriend
import com.olbyine.music.data.NeteaseMessage
import com.olbyine.music.data.NeteasePlaylistSummary
import com.olbyine.music.data.NeteaseSong
import com.olbyine.music.data.NeteaseTarget
import com.olbyine.music.data.NeteaseThread
import com.olbyine.music.data.NeteaseWikiContribution
import com.olbyine.music.data.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val NcmRed = Color(0xFFE5303C)
private val chatTime = SimpleDateFormat("M月d日 HH:mm", Locale.CHINA)

internal val LocalNeteaseLinks = staticCompositionLocalOf<((NeteaseTarget) -> Unit)?> { null }

internal val LocalNeteaseChat = staticCompositionLocalOf<((NeteaseThread) -> Unit)?> { null }

internal val LocalOpenArtist = staticCompositionLocalOf<((Long?, String) -> Unit)?> { null }

internal val LocalOpenArtistWith = staticCompositionLocalOf<((Long?, String, List<Pair<Long, String>>) -> Unit)?> { null }

@Composable
internal fun NeteaseChatScreen(client: NeteaseClient, thread: NeteaseThread, onBack: () -> Unit, currentTrackId: String? = null) {
    val messages = remember(thread.userId) { mutableStateListOf<NeteaseMessage>() }
    var loading by remember(thread.userId) { mutableStateOf(true) }
    var error by remember(thread.userId) { mutableStateOf<String?>(null) }
    var draft by rememberSaveable(thread.userId) { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val links = LocalNeteaseLinks.current
    val openProfile = LocalNeteaseProfile.current
    val density = LocalDensity.current
    val imeBottom = WindowInsets.ime.getBottom(density)
    var viewer by remember { mutableStateOf<String?>(null) }
    var emojiOpen by remember { mutableStateOf(false) }
    var plusOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val together = LocalListenTogether.current
    val toast: (String) -> Unit = { notice(context, it) }
    val reloadNow: suspend () -> Unit = {
        runCatching { client.messageHistory(thread.userId) }.onSuccess { fresh ->
            messages.clear()
            messages += fresh
            if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
        }
    }
    val sendResource: (String, Long, String) -> Unit = { type, id, title ->
        if (!sending) {
            sending = true
            scope.launch {
                runCatching { client.sendResource(thread.userId, type, id) }
                    .onSuccess { toast("已发送「$title」"); reloadNow() }
                    .onFailure { if (it is CancellationException) throw it; toast(it.message ?: "发送失败") }
                sending = false
            }
        }
    }
    if (menuOpen) ChatMenuSheet(client, thread, onDismiss = { menuOpen = false }, onCleared = { messages.clear() })
    if (picking) ResourcePickerSheet(client, onDismiss = { picking = false }) { type, id, title -> picking = false; plusOpen = false; sendResource(type, id, title) }
    viewer?.let { url ->
        val all = messages.mapNotNull { it.picture?.url }
        ImageViewer(all.ifEmpty { listOf(url) }, all.indexOf(url).coerceAtLeast(0), onDismiss = { viewer = null })
    }
    LaunchedEffect(thread.userId) {
        while (true) {
            try {
                val fresh = client.messageHistory(thread.userId)
                val grew = fresh.size != messages.size || fresh.lastOrNull()?.time != messages.lastOrNull()?.time
                if (grew) {
                    messages.clear()
                    messages += fresh
                    if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
                }
                error = null
            } catch (failure: Throwable) {
                if (failure is CancellationException) throw failure
                if (messages.isEmpty()) error = failure.message ?: "加载失败"
            }
            loading = false
            delay(8_000)
        }
    }
    LaunchedEffect(imeBottom > 0) {
        if (imeBottom > 0 && messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .clickable(remember { MutableInteractionSource() }, indication = null) {},
    ) {
        val (status, _) = rememberLoad(thread.userId) { client.userStatus(thread.userId) }
        val material = LocalStyleSpec.current.style == com.olbyine.music.data.UiStyle.MATERIAL
        Row(
            Modifier.fillMaxWidth()
                .background(if (material) colors.surfaceContainer else colors.background.copy(alpha = .96f))
                .drawBehind {
                    if (!material) drawRect(colors.onSurface.copy(alpha = .08f), topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - 1f),
                        size = androidx.compose.ui.geometry.Size(size.width, 1f))
                }
                .statusBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OlbyineIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack, size = 40.dp, iconSize = 20.dp)
            Spacer(Modifier.width(10.dp))
            Box {
                UrlImage(thread.avatarUrl, Modifier.size(38.dp).clip(CircleShape).background(colors.surfaceContainerHighest).clickable { openProfile?.invoke(thread.userId) })
                if (status.value != null) {
                    Box(
                        Modifier.align(Alignment.BottomEnd).size(11.dp).clip(CircleShape).background(colors.background).padding(2.dp)
                            .clip(CircleShape).background(Color(0xFF34C759)),
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(NeteaseRemarks.display(thread.userId, thread.nickname), style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                androidx.compose.animation.AnimatedVisibility(status.value != null) {
                    Text(status.value.orEmpty(), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            ButtonGroup(0.dp) {
                GhostIconButton(Icons.Rounded.Person, "主页", { openProfile?.invoke(thread.userId) }, size = 40.dp, iconSize = 20.dp, glass = true)
                GhostIconButton(Icons.Rounded.MoreHoriz, "更多", { menuOpen = true }, size = 40.dp, iconSize = 20.dp, glass = true)
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val bubbleMax = maxWidth * .78f
            LazyColumn(overscrollEffect = pageOverscroll(), modifier = Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (messages.isEmpty()) item(key = "state") { LoadingOrError(loading, error, {}, itemMotion()) }
                itemsIndexed(messages, key = { index, it -> "$index:${it.time}" }) { index, message ->
                    Column(itemMotion()) {
                        val previous = messages.getOrNull(index - 1)
                        if (previous == null || message.time - previous.time > 10 * 60_000L) {
                            Text(
                                chatTime.format(Date(message.time)),
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant.copy(alpha = .7f),
                            )
                        }
                        ChatRow(message, thread, bubbleMax, onCard = { card -> card.target?.let { target -> links?.invoke(target) } }, onImage = { viewer = it })
                    }
                }
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .background(if (material) colors.surfaceContainer else colors.background.copy(alpha = .96f))
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GhostIconButton(
                if (emojiOpen) Icons.Rounded.Keyboard else Icons.Rounded.EmojiEmotions,
                if (emojiOpen) "键盘" else "表情",
                { emojiOpen = !emojiOpen; if (emojiOpen) plusOpen = false },
                size = 40.dp,
                iconSize = 22.dp,
                tint = if (emojiOpen) controlAccent() else colors.onSurfaceVariant,
                glass = true,
            )
            Spacer(Modifier.width(4.dp))
            if (miuixStyle() || couiStyle()) {
                GlassTextField(draft, { draft = it }, "发送私信…", modifier = Modifier.weight(1f), maxLines = 5)
            } else BasicTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.weight(1f).heightIn(min = 42.dp).clip(softCorner(if (miuixStyle()) 16.dp else 21.dp)).background(colors.onSurface.copy(alpha = .07f)).padding(horizontal = 16.dp, vertical = 11.dp),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(controlAccent()),
                maxLines = 5,
                decorationBox = { inner ->
                    Box {
                        if (draft.isEmpty()) Text("发送私信…", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant.copy(alpha = .7f))
                        inner()
                    }
                },
            )
            Spacer(Modifier.width(4.dp))
            val plusTurn by androidx.compose.animation.core.animateFloatAsState(if (plusOpen) 45f else 0f, spring(dampingRatio = .7f, stiffness = 500f), label = "plusTurn")
            GhostIconButton(
                Icons.Rounded.Add,
                if (plusOpen) "收起" else "更多功能",
                { plusOpen = !plusOpen; if (plusOpen) emojiOpen = false },
                size = 40.dp,
                iconSize = 24.dp,
                tint = if (plusOpen) controlAccent() else colors.onSurfaceVariant,
                modifier = Modifier.graphicsLayer { rotationZ = plusTurn },
                glass = true,
            )
            Spacer(Modifier.width(4.dp))
            OlbyineIconButton(
                Icons.AutoMirrored.Rounded.Send,
                "发送",
                {
                    val text = draft.trim()
                    if (text.isNotEmpty() && !sending) {
                        sending = true
                        scope.launch {
                            try {
                                client.sendMessage(thread.userId, text)
                                messages += NeteaseMessage(true, text, System.currentTimeMillis())
                                draft = ""
                                listState.animateScrollToItem(messages.lastIndex)
                            } catch (failure: Throwable) {
                                if (failure is CancellationException) throw failure
                                error = failure.message ?: "发送失败"
                            }
                            sending = false
                        }
                    }
                },
                size = 44.dp,
                container = controlAccent(),
                tint = onControlAccent(),
                enabled = draft.isNotBlank() && !sending,
            )
        }
        androidx.compose.animation.AnimatedVisibility(
            emojiOpen,
            enter = androidx.compose.animation.expandVertically(spring(dampingRatio = .9f, stiffness = 420f)) + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.shrinkVertically(spring(dampingRatio = .9f, stiffness = 420f)) + androidx.compose.animation.fadeOut(),
        ) {
            EmojiPanel({ code -> if (draft.length + code.length <= 500) draft += code }, Modifier.padding(top = 8.dp))
        }
        androidx.compose.animation.AnimatedVisibility(
            plusOpen,
            enter = androidx.compose.animation.expandVertically(spring(dampingRatio = .9f, stiffness = 420f)) + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.shrinkVertically(spring(dampingRatio = .9f, stiffness = 420f)) + androidx.compose.animation.fadeOut(),
        ) {
            val currentSong = currentTrackId?.takeIf { it.startsWith("ncm:") }?.removePrefix("ncm:")?.toLongOrNull()
            ChatPlusPanel(
                onMusic = { picking = true },
                onCurrent = currentSong?.let { id -> {
                    scope.launch {
                        val title = runCatching { client.song(id)?.title }.getOrNull() ?: "当前播放"
                        sendResource("song", id, title)
                    }
                    Unit
                } },
                onTogether = {
                    val controller = together
                    when {
                        controller == null -> toast("一起听暂不可用")
                        controller.state.value.room != null -> { controller.inviteFriend(thread.userId); toast("正在发送一起听邀请…"); scope.launch { delay(2500); reloadNow() } }
                        else -> { controller.showPanel("setup"); toast("先开一个一起听房间，再在房间里点「私信邀请」") }
                    }
                },
            )
        }
        }
    }
}

@Composable
private fun ChatRow(message: NeteaseMessage, thread: NeteaseThread, bubbleMax: Dp, onCard: (NeteaseCard) -> Unit, onImage: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (message.fromMe) Arrangement.End else Arrangement.Start, verticalAlignment = Alignment.Top) {
        if (!message.fromMe) {
            UrlImage(thread.avatarUrl, Modifier.size(34.dp).clip(CircleShape).background(colors.surfaceContainerHighest))
            Spacer(Modifier.width(8.dp))
        }
        var menu by remember { mutableStateOf(false) }
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val copy: (String, String) -> Unit = { label, value ->
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, value))
            menu = false
        }
        Column(
            Modifier.widthIn(max = bubbleMax).combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { message.picture?.let { onImage(it.url) } ?: message.card?.let(onCard) },
                onLongClick = { menu = true },
            ),
            horizontalAlignment = if (message.fromMe) Alignment.End else Alignment.Start,
        ) {
            OlbyineDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (message.text.isNotBlank()) GlassMenuItem("复制文字", { copy("私信", message.text) }, icon = Icons.Rounded.ContentCopy)
                message.card?.target?.let { target ->
                    val link = when (target) {
                        is NeteaseTarget.Web -> target.url
                        is NeteaseTarget.ListenTogether -> runCatching { com.olbyine.music.data.ListenTogetherProtocol.parseInvitation(target.url).link() }.getOrDefault(target.url)
                        else -> null
                    }
                    if (link != null) GlassMenuItem("复制链接", { copy("链接", link) }, icon = Icons.Rounded.Link)
                }
                message.picture?.let { picture ->
                    GlassMenuItem("保存图片", {
                        menu = false
                        scope.launch {
                            val ok = saveRemoteImage(context, picture.url)
                            notice(context, if (ok) "已保存到 图片/Olbyine" else "保存失败")
                        }
                    }, icon = Icons.Rounded.Download)
                    GlassMenuItem("添加到表情包", {
                        menu = false
                        val added = StickerStore.add(context, picture.url)
                        notice(context, if (added) "已添加到表情包" else "表情包里已经有了")
                    }, icon = Icons.Rounded.EmojiEmotions)
                }
                if (message.raw.isNotBlank()) GlassMenuItem("复制原始数据", { copy("消息数据", message.raw) }, icon = Icons.Rounded.ContentCopy)
            }
            if (message.text.isNotBlank()) {
                val (fill, ink) = chatBubbleColors(message.fromMe)
                val corner = when (LocalStyleSpec.current.style) {
                    com.olbyine.music.data.UiStyle.IOS -> 19.dp
                    com.olbyine.music.data.UiStyle.HYPEROS -> 20.dp
                    com.olbyine.music.data.UiStyle.MATERIAL -> 20.dp
                    else -> 16.dp
                }
                val tail = if (LocalStyleSpec.current.style == com.olbyine.music.data.UiStyle.MATERIAL) 4.dp else 6.dp
                EmojiText(
                    message.text,
                    Modifier
                        .clip(RoundedCornerShape(topStart = corner, topEnd = corner, bottomStart = if (message.fromMe) corner else tail, bottomEnd = if (message.fromMe) tail else corner))
                        .background(fill)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    color = ink,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            message.picture?.let { picture ->
                if (message.text.isNotBlank()) Spacer(Modifier.height(6.dp))
                val ratio = picture.ratio.takeIf { it > 0f }?.coerceIn(.45f, 2.2f) ?: 1f
                val width = if (picture.sticker) 132.dp else minOf(bubbleMax, 210.dp)
                RemotePicture(
                    picture.url,
                    Modifier.width(width).aspectRatio(ratio)
                        .clip(RoundedCornerShape(if (picture.sticker) 10.dp else 16.dp))
                        .background(if (picture.sticker) Color.Transparent else colors.surfaceContainerHighest),
                    fit = picture.sticker,
                    maxEdge = 720,
                )
            }
            message.card?.let { card ->
                if (message.text.isNotBlank()) Spacer(Modifier.height(6.dp))
                MessageCard(card, Modifier.widthIn(min = 220.dp), onClick = { onCard(card) })
            }
        }
    }
}

@Composable
private fun chatBubbleColors(fromMe: Boolean): Pair<Color, Color> {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    return when (LocalStyleSpec.current.style) {
        com.olbyine.music.data.UiStyle.IOS ->
            if (fromMe) (if (dark) Color(0xFF3A3A3C) else Color(0xFF1C1C1E)) to Color.White
            else (if (dark) Color(0xFF262629) else Color(0xFFE9E9EB)) to colors.onSurface
        com.olbyine.music.data.UiStyle.MATERIAL ->
            if (fromMe) colors.primaryContainer to colors.onPrimaryContainer else colors.surfaceContainerHigh to colors.onSurface
        else ->
            if (fromMe) colors.primary to colors.onPrimary
            else (if (dark) Color.White.copy(alpha = .10f) else Color.White) to colors.onSurface
    }
}

@Composable
private fun MessageCard(card: NeteaseCard, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val wide = (card.label == "通知" || card.target is NeteaseTarget.ListenTogether) && card.imageUrl != null
    val (fill, _) = chatBubbleColors(false)
    Column(
        modifier
            .clip(softCorner(16.dp))
            .background(fill),
    ) {
        if (wide) {
            UrlImage(card.imageUrl, Modifier.fillMaxWidth().aspectRatio(2f).background(colors.surfaceContainerHighest))
        }
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!wide) {
                UrlImage(card.imageUrl?.let { if (it.contains("?")) it else "$it?param=160y160" }, Modifier.size(54.dp).clip(RoundedCornerShape(10.dp)).background(colors.surfaceContainerHighest)) {
                    StyledIcon(Icons.Rounded.Link, null, Modifier.padding(14.dp), tint = colors.onSurfaceVariant)
                }
                Spacer(Modifier.width(10.dp))
            }
            Column(Modifier.weight(1f, fill = false)) {
                Text(card.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (card.subtitle.isNotBlank()) {
                    Text(card.subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Badge(card.label, color = NcmRed, filled = true)
                    if (card.target != null) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when (card.target) {
                                is NeteaseTarget.Song -> "点击播放"
                                is NeteaseTarget.ListenTogether -> "点击加入"
                                is NeteaseTarget.Web -> "点击打开"
                                else -> "点击查看"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary,
                        )
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun NeteaseWebScreen(client: NeteaseClient, url: String, onBack: () -> Unit, backEnabled: Boolean = true) {
    val context = LocalContext.current
    val links = LocalNeteaseLinks.current
    var title by remember(url) { mutableStateOf("") }
    var progress by remember(url) { mutableStateOf(0) }
    var web by remember { mutableStateOf<WebView?>(null) }
    // 页面画出第一帧前先藏着，避免白底闪一下；活动页常见的反复跳转在这里截住
    var painted by remember(url) { mutableStateOf(false) }
    val reveal by androidx.compose.animation.core.animateFloatAsState(if (painted) 1f else 0f, androidx.compose.animation.core.tween(220), label = "webReveal")
    val hops = remember(url) { ArrayList<Pair<String, Long>>() }
    LaunchedEffect(url) {
        kotlinx.coroutines.delay(2_500)
        painted = true
    }
    BackHandler(enabled = backEnabled) {
        val view = web
        if (view != null && view.canGoBack()) view.goBack() else onBack()
    }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(colors.background).clickable(remember { MutableInteractionSource() }, indication = null) {}) {
        Row(Modifier.fillMaxWidth().background(colors.surfaceContainer).statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            OlbyineIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack, size = 40.dp, iconSize = 20.dp)
            Spacer(Modifier.width(10.dp))
            Text(title.ifBlank { "网易云音乐" }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            ButtonGroup(0.dp) {
                GhostIconButton(Icons.Rounded.Refresh, "刷新", { web?.reload() }, size = 40.dp, iconSize = 20.dp, glass = true)
                GhostIconButton(Icons.AutoMirrored.Rounded.OpenInNew, "在浏览器打开", { openExternal(context, web?.url ?: url) }, size = 40.dp, iconSize = 20.dp, glass = true)
            }
        }
        if (progress in 1..99) {
            Box(Modifier.fillMaxWidth().height(2.dp).background(colors.surfaceContainerHighest)) {
                Box(Modifier.fillMaxWidth(progress / 100f).height(2.dp).background(colors.primary))
            }
        }
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth().navigationBarsPadding().graphicsLayer { alpha = reveal },
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(colors.background.toArgb())
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    if (desktopPage(url)) {
                        settings.userAgentString = DESKTOP_UA
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                    }
                    val cookies = CookieManager.getInstance()
                    cookies.setAcceptCookie(true)
                    cookies.setAcceptThirdPartyCookies(this, true)
                    client.webCookie()?.let { value ->
                        cookies.setCookie("https://music.163.com", "MUSIC_U=$value; Domain=.music.163.com; Path=/")
                        cookies.setCookie("https://music.163.com", "os=android; Domain=.music.163.com; Path=/")
                    }
                    webChromeClient = object : android.webkit.WebChromeClient() {
                        override fun onProgressChanged(view: WebView, newProgress: Int) { progress = newProgress }
                        override fun onReceivedTitle(view: WebView, value: String?) { title = value.orEmpty() }

                        override fun onJsPrompt(view: WebView, url: String?, message: String?, defaultValue: String?, result: android.webkit.JsPromptResult): Boolean {
                            val text = message.orEmpty().trim()
                            if (text.startsWith("{") && text.contains("\"method\"")) {
                                result.cancel()
                                return true
                            }
                            return false
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onPageCommitVisible(view: WebView, url: String?) { painted = true }

                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            var target = request.url.toString()
                            var scheme = request.url.scheme?.lowercase()
                            if (scheme == "intent") {
                                // 活动页唤起客户端用的 intent://，取出里面真正的地址
                                val inner = runCatching { Intent.parseUri(target, Intent.URI_INTENT_SCHEME) }.getOrNull()
                                val fallback = inner?.getStringExtra("browser_fallback_url")
                                target = inner?.dataString ?: fallback ?: return true
                                scheme = Uri.parse(target).scheme?.lowercase()
                                if (scheme != "http" && scheme != "https" && scheme != "orpheus") return true
                            }
                            if (request.isForMainFrame) {
                                val now = android.os.SystemClock.uptimeMillis()
                                hops.removeAll { now - it.second > 4_000 }
                                hops += target to now
                                // 4 秒内跳回同一个地址 3 次以上就是跳转死循环，直接拦住不再刷新
                                if (hops.count { it.first == target } >= 3) return true
                            }
                            val resolved = com.olbyine.music.data.NeteaseLinks.resolve(target)
                            if (resolved is NeteaseTarget.ListenTogether) {
                                if (request.isForMainFrame) links?.invoke(resolved)
                                return true
                            }
                            if (scheme == "http" || scheme == "https") {
                                if (target == request.url.toString()) return false
                                if (request.isForMainFrame) view.loadUrl(target)
                                return true
                            }
                            if (resolved != null && resolved !is NeteaseTarget.Web) links?.invoke(resolved)
                            else if (resolved is NeteaseTarget.Web && request.isForMainFrame && resolved.url != view.url) view.loadUrl(resolved.url)
                            return true
                        }
                    }
                    loadUrl(url)
                    web = this
                }
            },
            onRelease = { it.destroy() },
        )
    }
}

private const val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36"

private fun desktopPage(url: String): Boolean {
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
    return uri.host.equals("music.163.com", ignoreCase = true) && (url.contains("/#/") || url.contains("/st/wiki") || url.contains("wiki"))
}

internal fun openExternal(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private enum class ArtistTab(val label: String) { SONGS("热门歌曲"), ALBUMS("专辑"), ABOUT("艺人介绍") }

@Composable
internal fun NeteaseArtistScreen(
    client: NeteaseClient,
    artistId: Long?,
    artistName: String,
    currentTrackId: String?,
    onBack: () -> Unit,
    onPlay: (List<NeteaseSong>, Int) -> Unit,
    onOpenAlbum: (NeteasePlaylistSummary) -> Unit,
    onAccount: (Long) -> Unit = {},
    relatedArtists: List<Pair<Long, String>> = emptyList(),
    onOpenArtist: (Long?, String) -> Unit = { _, _ -> },
) {
    val (resolved, retryId) = rememberLoad(artistId, artistName) { artistId ?: client.findArtist(artistName)?.id ?: error("网易云上没有找到「$artistName」") }
    val id = resolved.value
    val (home, retryHome) = rememberLoad(id) { id?.let { client.artistHome(it) } }
    val (songs, _) = rememberLoad(id) { id?.let { client.artistTopSongs(it) }.orEmpty() }
    val (albums, _) = rememberLoad(id) { id?.let { client.artistAlbums(it) }.orEmpty() }
    val (followedIds, _) = rememberLoad(id, client.signedIn) {
        if (client.signedIn && id != null) client.followingArtistIds() else emptySet()
    }
    var tab by rememberSaveable(id) { mutableStateOf(ArtistTab.SONGS) }
    val roster = remember(relatedArtists, artistName) {
        (listOf<Pair<Long?, String>>(artistId to artistName) + relatedArtists.map { it.first as Long? to it.second })
            .filter { it.second.isNotBlank() }
            .distinctBy { it.second }
    }
    val rosterIndex = remember(roster, artistName) { roster.indexOfFirst { it.second == artistName }.coerceAtLeast(0) }
    val hasSiblings = roster.size > 1
    val colors = MaterialTheme.colorScheme
    val artist = home.value
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val followContext = LocalContext.current
    val followScope = rememberCoroutineScope()
    var followedNow by remember(artist?.id, artist?.followed, followedIds.value) {
        mutableStateOf(artist?.followed == true || followedIds.value?.contains(artist?.id) == true)
    }
    var followPending by remember(artist?.id) { mutableStateOf(false) }
    val toggleFollow: () -> Unit = toggle@{
        if (!client.signedIn) {
            notice(followContext, "关注艺人需要先登录网易云音乐")
            return@toggle
        }
        val artistKey = artist?.id ?: return@toggle
        if (followPending) return@toggle
        val target = !followedNow
        followedNow = target
        followPending = true
        followScope.launch {
            runCatching { client.setFollowArtist(artistKey, target) }.onFailure { failure ->
                followedNow = !target
                notice(followContext, failure.message ?: "操作失败")
            }
            followPending = false
        }
    }
    val artistInfo: @Composable () -> Unit = {
        Column {
                        UrlImage(artist?.avatarUrl, Modifier.size(92.dp).clip(CircleShape).border(2.dp, colors.background, CircleShape).background(colors.surfaceContainerHighest), edge = 400) {
                            StyledIcon(Icons.Rounded.Person, null, Modifier.padding(24.dp), tint = colors.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(artist?.name ?: artistName, style = MaterialTheme.typography.headlineMedium, fontWeight = titleWeight(FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (!artist?.alias.isNullOrBlank()) Text(artist?.alias.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        if (!artist?.identity.isNullOrBlank()) Text(artist?.identity.orEmpty(), style = MaterialTheme.typography.bodySmall, color = NcmRed)
                        if (artist != null) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                listOfNotNull(
                                    artist.songCount.takeIf { it > 0 }?.let { "单曲 $it" },
                                    artist.albumCount.takeIf { it > 0 }?.let { "专辑 $it" },
                                    artist.mvCount.takeIf { it > 0 }?.let { "MV $it" },
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            visible = resolved.error != null || home.error != null,
                            enter = androidx.compose.animation.fadeIn(tween(200)) + androidx.compose.animation.expandVertically(tween(220, easing = OlbyineTokens.Motion.easeOut)),
                            exit = androidx.compose.animation.fadeOut(tween(100)) + androidx.compose.animation.shrinkVertically(tween(180, easing = OlbyineTokens.Motion.easeOut)),
                        ) {
                            LoadingOrError(false, resolved.error ?: home.error, { retryId(); retryHome() })
                        }
                        Spacer(Modifier.height(12.dp))
                        androidx.compose.foundation.layout.FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PillButton("播放热门歌曲", { songs.value?.takeIf { it.isNotEmpty() }?.let { onPlay(it, 0) } }, icon = Icons.Rounded.PlayArrow, enabled = !songs.value.isNullOrEmpty(), height = 40.dp)
                            if (client.signedIn) {
                                val context = LocalContext.current
                                val scope = rememberCoroutineScope()
                                var followed by remember(artist?.id, artist?.followed, followedIds.value) {
                                    mutableStateOf(artist?.followed == true || followedIds.value?.contains(artist?.id) == true)
                                }
                                var pending by remember(artist?.id) { mutableStateOf(false) }
                                PillButton(
                                    if (followed) "已关注" else "关注",
                                    onClick = {
                                        val target = !followed
                                        val artistKey = artist?.id ?: return@PillButton
                                        if (pending) return@PillButton
                                        followed = target
                                        pending = true
                                        scope.launch {
                                            runCatching { client.setFollowArtist(artistKey, target) }.onFailure { failure ->
                                                followed = !target
                                                notice(context, failure.message ?: "操作失败")
                                            }
                                            pending = false
                                        }
                                    },
                                    icon = if (followed) Icons.Rounded.Check else Icons.Rounded.PersonAdd,
                                    style = if (followed) PillStyle.TONAL else PillStyle.FILLED,
                                    height = 40.dp,
                                )
                            }
                            val account = artist?.accountUserId ?: 0L
                            if (account > 0) PillButton("个人主页", { onAccount(account) }, icon = Icons.Rounded.Person, style = PillStyle.TONAL, height = 40.dp)
                        }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.background).clickable(remember { MutableInteractionSource() }, indication = null) {}) {
        // 手机横屏：头图、头像、名字和按钮固定在左栏，右侧只滚动标签页和列表
        val landscape = maxWidth > maxHeight && maxHeight < 500.dp
        val sideInsets = WindowInsets.displayCutout.union(WindowInsets.navigationBars)
        val panelWidth = minOf(maxWidth * .38f, 360.dp)
        if (!landscape) {
            ArtistHeroPage(
                client = client,
                artistName = artistName,
                artist = artist,
                songs = songs.value,
                songsLoading = songs.loading || resolved.loading,
                songsError = songs.error,
                albums = albums.value,
                albumsLoading = albums.loading || resolved.loading,
                error = resolved.error ?: home.error,
                onRetry = { retryId(); retryHome() },
                followed = followedNow,
                onToggleFollow = toggleFollow,
                currentTrackId = currentTrackId,
                siblings = roster.filter { it.second != artistName },
                listState = listState,
                screenHeight = maxHeight,
                onBack = onBack,
                onPlay = onPlay,
                onOpenAlbum = onOpenAlbum,
                onAccount = onAccount,
                onOpenArtist = onOpenArtist,
            )
        } else Row(Modifier.fillMaxSize()) {
        if (landscape) {
            Box(Modifier.width(panelWidth).fillMaxHeight().clipToBounds()) {
                val heroGlass = rememberGlassLayer()
                Box(Modifier.fillMaxSize().glassLayer(heroGlass)) {
                UrlImage(artist?.coverUrl ?: artist?.avatarUrl, Modifier.fillMaxSize().background(colors.surfaceContainerHighest), edge = 1_280)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .30f), Color.Transparent, colors.background.copy(alpha = .9f), colors.background))))
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(.7f to Color.Transparent, 1f to colors.background)))
                }
                GlassFrom(heroGlass) {
                Box(
                    Modifier.fillMaxSize()
                        .windowInsetsPadding(sideInsets.only(WindowInsetsSides.Start))
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(start = 20.dp, end = 12.dp, top = 52.dp, bottom = 14.dp),
                    contentAlignment = Alignment.BottomStart,
                ) {
                    Column(Modifier.pageVerticalScroll(rememberScrollState())) { artistInfo() }
                }
                Box(Modifier.windowInsetsPadding(sideInsets.only(WindowInsetsSides.Start)).statusBarsPadding().padding(10.dp)) {
                    OlbyineIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack, size = 40.dp, iconSize = 20.dp)
                }
                }
            }
        }
        LazyColumn(
            overscrollEffect = pageOverscroll(),
            modifier = Modifier.weight(1f).fillMaxHeight()
                .then(if (landscape) Modifier.windowInsetsPadding(sideInsets.only(WindowInsetsSides.End)) else Modifier),
            state = listState,
            contentPadding = PaddingValues(
                top = if (landscape) WindowInsets.statusBars.asPaddingValues().calculateTopPadding() else 0.dp,
                bottom = 32.dp + LocalOverlayMiniInset.current,
            ),
        ) {
            if (!landscape) item(key = "head") {
                Box(Modifier.fillMaxWidth().clipToBounds()) {
                    val heroGlass = rememberGlassLayer()
                    Box(Modifier.fillMaxWidth().height(260.dp).glassLayer(heroGlass).parallaxHeader(listState)) {
                        UrlImage(artist?.coverUrl ?: artist?.avatarUrl, Modifier.fillMaxWidth().height(260.dp).background(colors.surfaceContainerHighest), edge = 1_280)
                        Box(Modifier.fillMaxWidth().height(260.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .35f), Color.Transparent, colors.background))))
                    }
                    GlassFrom(heroGlass) {
                    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 176.dp)) {
                        artistInfo()
                    }
                    Box(Modifier.statusBarsPadding().padding(10.dp)) {
                        OlbyineIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack, size = 40.dp, iconSize = 20.dp)
                    }
                    }
                }
            }
            item(key = "tabs") {
                PillTabs(ArtistTab.entries.map { it to it.label }, tab, { tab = it }, Modifier.padding(top = 14.dp, bottom = 6.dp))
            }
            when (tab) {
                ArtistTab.SONGS -> {
                    val list = songs.value.orEmpty()
                    if (list.isEmpty() && (songs.loading || resolved.loading)) skeletonRows(8)
                    else if (list.isEmpty()) item(key = "songs-empty") { LoadingOrError(false, songs.error, {}, itemMotion()) }
                    itemsIndexed(list, key = { index, it -> "s$index:${it.id}" }) { index, song ->
                        Box(itemMotion().padding(horizontal = 10.dp)) {
                            NeteaseSongRow(song, current = currentTrackId == NeteaseSong.trackId(song.id)) { onPlay(list, index) }
                        }
                    }
                }
                ArtistTab.ALBUMS -> {
                    val list = albums.value.orEmpty()
                    if (list.isEmpty() && (albums.loading || resolved.loading)) {
                        items(3, key = { "album-skeleton-$it" }) {
                            Row(itemMotion().fillMaxWidth().padding(horizontal = 10.dp)) { SkeletonCard(Modifier.weight(1f)); SkeletonCard(Modifier.weight(1f)) }
                        }
                    } else if (list.isEmpty()) item(key = "albums-empty") { LoadingOrError(false, albums.error, {}, itemMotion()) }
                    val rows = list.chunked(2)
                    itemsIndexed(rows, key = { index, _ -> "a$index" }) { _, row ->
                        Row(itemMotion().fillMaxWidth().padding(horizontal = 10.dp)) {
                            row.forEach { album -> NeteaseCoverCard(album, { onOpenAlbum(album) }, Modifier.weight(1f)) }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
                ArtistTab.ABOUT -> item(key = "about") {
                    Column(itemMotion().padding(horizontal = 20.dp, vertical = 8.dp)) {
                        if (artist == null) {
                            LoadingOrError(home.loading, home.error, retryHome)
                        } else {
                            if (artist.briefDesc.isNotBlank()) {
                                Text("简介", style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold))
                                Spacer(Modifier.height(6.dp))
                                Text(artist.briefDesc, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface.copy(alpha = .86f))
                                Spacer(Modifier.height(18.dp))
                            }
                            artist.sections.forEach { (heading, text) ->
                                if (heading.isNotBlank()) {
                                    Text(heading, style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold))
                                    Spacer(Modifier.height(6.dp))
                                }
                                Text(text, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface.copy(alpha = .86f))
                                Spacer(Modifier.height(18.dp))
                            }
                            if (artist.briefDesc.isBlank() && artist.sections.isEmpty()) {
                                Text("网易云上还没有这位艺人的介绍", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                            }
                            val siblings = roster.filter { it.second != artistName }
                            if (siblings.isNotEmpty()) {
                                Spacer(Modifier.height(18.dp))
                                Text("合作艺人", style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold))
                                Spacer(Modifier.height(8.dp))
                                androidx.compose.foundation.layout.FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    siblings.forEach { artistEntry ->
                                        if (vendorSettings()) VendorChip(artistEntry.second, false) { onOpenArtist(artistEntry.first, artistEntry.second) }
                                        else Box(
                                            Modifier.glassPlate(colors.onSurface.copy(alpha = .08f), shape = RoundedCornerShape(50), live = false)
                                                .clickable { onOpenArtist(artistEntry.first, artistEntry.second) }
                                                .padding(horizontal = 14.dp, vertical = 8.dp),
                                        ) {
                                            Text(artistEntry.second, style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item(key = "bottom") { Spacer(Modifier.navigationBarsPadding()) }
        }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SongWikiSection(
    client: NeteaseClient,
    track: Track,
    resolveId: suspend (Track) -> Long?,
    onContribute: (Long) -> Unit,
    onHistory: (Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ink = MaterialTheme.colorScheme.onBackground
    val state by produceState<SongWikiState?>(null, track.id) {
        value = runCatching {
            val id = resolveId(track)
            if (id == null) SongWikiState(null, emptyList(), emptyList(), null)
            else SongWikiState(
                id,
                runCatching { client.songFacts(id) }.getOrDefault(emptyList()),
                runCatching { client.songWiki(id) }.getOrDefault(emptyList()),
                runCatching { client.songMemory(id) }.getOrNull(),
            )
        }.getOrElse { SongWikiState(null, emptyList(), emptyList(), null) }
    }
    Column(modifier.fillMaxWidth()) {
        Overline("歌曲百科", color = ink.copy(alpha = .6f), eyebrow = true, modifier = Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(14.dp))
        Column(
            Modifier.fillMaxWidth().clip(softCorner(20.dp)).background(Color.White.copy(alpha = .08f))
                .border(0.7.dp, Color.White.copy(alpha = .1f), softCorner(20.dp)).padding(16.dp),
        ) {
            SwapContent(state, Modifier.fillMaxWidth()) { current ->
            Column(Modifier.fillMaxWidth()) {
            when {
                current == null -> Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
                    OlbyineSpinner(Modifier.size(24.dp), strokeWidth = 2.dp, color = ink.copy(alpha = .7f))
                }
                current.id == null -> Text("网易云上没有找到这首歌，暂时没有百科", style = MaterialTheme.typography.bodyMedium, color = ink.copy(alpha = .55f))
                else -> {
                    if (current.facts.isEmpty() && current.sections.isEmpty()) {
                        Text(
                            if (client.signedIn) "这首歌还没有百科内容，来做第一个共建者吧" else "这首歌暂无公开百科；登录网易云后可看到作词、作曲等资料",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ink.copy(alpha = .55f),
                        )
                    }
                    current.facts.forEach { (label, value) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            Text(label, Modifier.width(72.dp), style = MaterialTheme.typography.labelLarge, color = ink.copy(alpha = .55f))
                            Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = ink.copy(alpha = .9f))
                        }
                    }
                    val wikiContext = LocalContext.current
                    wikiSections(current).filterNot { isContributors(it.title) }.map(::splitWikiSection).forEach { section ->
                        Spacer(Modifier.height(12.dp))
                        if (section.title.isNotBlank()) {
                            Text(section.title, style = MaterialTheme.typography.titleSmall, fontWeight = titleWeight(FontWeight.SemiBold), color = ink)
                            Spacer(Modifier.height(6.dp))
                        }
                        val tiles = memoryTiles(section.entries)
                        if (tiles != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                tiles.chunked(2).forEach { pair ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        pair.forEach { (label, value) ->
                                            Column(
                                                Modifier
                                                    .weight(1f)
                                                    .clip(softCorner(14.dp))
                                                    .background(ink.copy(alpha = .10f))
                                                    .border(0.7.dp, ink.copy(alpha = .10f), softCorner(14.dp))
                                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                            ) {
                                                Text(label, style = MaterialTheme.typography.labelMedium, color = ink.copy(alpha = .6f))
                                                Spacer(Modifier.height(3.dp))
                                                Text(value, style = MaterialTheme.typography.bodyMedium, color = ink.copy(alpha = .92f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        } else if (section.title.contains("相似")) {
                            val wikiLinks = LocalNeteaseLinks.current
                            val rowScope = rememberCoroutineScope()
                            val similarExpanded = remember(track.id) { mutableStateMapOf<String, Boolean>() }
                            val expanded = similarExpanded[section.title] == true
                            val head = section.entries.take(3)
                            val rest = section.entries.drop(3)
                            val entryRow: @Composable (com.olbyine.music.data.NeteaseWikiEntry) -> Unit = { entry ->
                                val (label, value) = wikiLabelValue(entry)
                                LibraryListRow(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(softCorner(14.dp))
                                        .background(ink.copy(alpha = .07f))
                                        .then(
                                            if (wikiLinks != null) {
                                                Modifier.clickable { wikiOpenEntry(entry, client, wikiLinks, rowScope) { msg -> notice(wikiContext, msg) } }
                                            } else {
                                                Modifier
                                            },
                                        ),
                                    PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                ) {
                                    val similarSongId = (entry.target as? com.olbyine.music.data.NeteaseTarget.Song)?.id
                                    var fetchedCover by remember(entry.title, similarSongId) { mutableStateOf<String?>(null) }
                                    LaunchedEffect(similarSongId, entry.imageUrl) {
                                        if (entry.imageUrl == null && similarSongId != null) {
                                            fetchedCover = runCatching { client.songDetails(listOf(similarSongId)).firstOrNull()?.coverUrl }.getOrNull()
                                        }
                                    }
                                    val cover = entry.imageUrl ?: fetchedCover
                                    val thumb = cover?.let { if (it.contains("?")) "$it&param=200y200" else "$it?param=200y200" }
                                    if (thumb != null) {
                                        UrlImage(thumb, Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)))
                                    } else {
                                        Box(Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)).background(ink.copy(alpha = .08f)))
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            entry.title.ifBlank { value },
                                            style = libraryTitleStyle(),
                                            color = ink.copy(alpha = .95f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val subtitle = if (label != null) value else entry.text
                                        if (subtitle.isNotBlank()) {
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                subtitle,
                                                style = librarySummaryStyle(),
                                                color = ink.copy(alpha = .6f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                head.forEach { entryRow(it) }
                                AnimatedVisibility(
                                    visible = expanded,
                                    enter = expandVertically(animationSpec = tween(260)) + fadeIn(animationSpec = tween(180)),
                                    exit = shrinkVertically(animationSpec = tween(220)) + fadeOut(animationSpec = tween(120)),
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        rest.forEach { entryRow(it) }
                                    }
                                }
                                if (section.entries.size > 3) {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .glassPlate(ink.copy(alpha = .05f), shape = RoundedCornerShape(14.dp), corner = 14.dp, live = false)
                                            .clickable { similarExpanded[section.title] = !expanded }
                                            .padding(vertical = 10.dp),
                                        horizontalArrangement = Arrangement.Center,
                                    ) {
                                        Text(
                                            if (expanded) "收起" else "展开全部 " + section.entries.size + " 首",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = ink.copy(alpha = .72f),
                                        )
                                    }
                                }
                            }
                        } else {
                            val reviewEntries = section.entries.filter { it.title.contains("乐评") || it.title.contains("歌评") }
                            reviewEntries.forEach { entry ->
                                val author = entry.title.substringAfter("乐评来自 ", "").trim()
                                Column(
                                    Modifier.fillMaxWidth().clip(softCorner(14.dp))
                                        .background(ink.copy(alpha = .07f))
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("乐评", style = MaterialTheme.typography.labelLarge, color = ink.copy(alpha = .55f))
                                        if (author.isNotBlank()) {
                                            Spacer(Modifier.weight(1f))
                                            Text(
                                                author,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = ink.copy(alpha = .45f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    val body = entry.text.ifBlank { entry.title }
                                    if (body.isNotBlank()) {
                                        Spacer(Modifier.height(6.dp))
                                        Text(body, style = MaterialTheme.typography.bodyMedium, color = ink.copy(alpha = .9f))
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            section.entries.filterNot { it.title.contains("乐评") || it.title.contains("歌评") }.forEach { entry ->
                                val wikiLinks = LocalNeteaseLinks.current
                                Row(
                                    Modifier
                                        .clip(softCorner(12.dp))
                                        .background(ink.copy(alpha = .08f))
                                        .then(
                                            if (wikiLinks != null) {
                                                val entryScope = rememberCoroutineScope()
                                                Modifier.clickable { wikiOpenEntry(entry, client, wikiLinks, entryScope) { msg -> notice(wikiContext, msg) } }
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (entry.imageUrl != null) {
                                        UrlImage(entry.imageUrl, Modifier.size(28.dp).clip(RoundedCornerShape(6.dp)))
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    val (label, value) = wikiLabelValue(entry)
                                    Column {
                                        if (label != null) Text(label, style = MaterialTheme.typography.labelMedium, color = ink.copy(alpha = .6f))
                                        if (value.isNotBlank()) {
                                            if (label != null) Spacer(Modifier.height(2.dp))
                                            Text(value, style = MaterialTheme.typography.bodyMedium, color = ink.copy(alpha = .92f), maxLines = if (label == "接口返回") 10 else 3, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                            }
                        }
                    }
                }
            }
            }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val id = state?.id
                WikiChip("参与百科共建", Icons.Rounded.Edit, enabled = id != null) { id?.let(onContribute) }
                WikiChip("共建记录", Icons.Rounded.History, enabled = true) { onHistory(id) }
            }
        }
    }
}

private fun memoryTiles(entries: List<com.olbyine.music.data.NeteaseWikiEntry>): List<Pair<String, String>>? {
    val parts = entries.flatMap { entry -> (entry.title + "\u3001" + entry.text).split('\u3001', '\uff0c', ',', '\n', '|') }
        .map { it.trim() }
        .filter { it.isNotBlank() }
    if (parts.isEmpty()) return null
    if (parts.none { part -> WikiValueLabels.any { part.startsWith(it) } }) return null
    val tiles = ArrayList<Pair<String, String>>()
    var label: String? = null
    val value = StringBuilder()
    fun flush() {
        val current = label ?: return
        tiles += current to value.toString().trim()
        value.clear()
    }
    parts.forEach { part ->
        val hit = WikiValueLabels.firstOrNull { part.startsWith(it) }
        if (hit != null) {
            flush()
            label = hit
            val rest = part.removePrefix(hit).trim(' ', '\u3000', '\uff1a', ':', '\u00b7', '-', '/', '\u3001')
            if (rest.isNotBlank()) value.append(rest)
        } else if (label != null) {
            if (value.isNotEmpty()) value.append(' ')
            value.append(part)
        }
    }
    flush()
    return tiles.takeIf { it.isNotEmpty() }
}

private val WikiValueLabels = listOf("第一次听", "累计播放", "播放最多", "最近一次听", "累计播放时长", "听歌时长")

private fun wikiLabelValue(entry: com.olbyine.music.data.NeteaseWikiEntry): Pair<String?, String> {
    val title = entry.title.trim()
    val text = entry.text.trim()
    val separator = charArrayOf(' ', '\u3000', '：', ':', '·', '-', '/')
    WikiValueLabels.firstOrNull { title.startsWith(it) }?.let { label ->
        val rest = title.removePrefix(label).trim(*separator)
        return label to rest.ifBlank { text }
    }
    WikiValueLabels.firstOrNull { text.startsWith(it) }?.let { label ->
        val rest = text.removePrefix(label).trim(*separator)
        return label to rest.ifBlank { title }
    }
    return title.ifBlank { null } to text
}

private data class SongWikiState(
    val id: Long?,
    val facts: List<Pair<String, String>>,
    val sections: List<com.olbyine.music.data.NeteaseWikiSection>,
    val memory: com.olbyine.music.data.NeteaseClient.MusicMemory?,
)

private fun wikiSections(state: SongWikiState): List<com.olbyine.music.data.NeteaseWikiSection> {
    val memory = state.memory
    fun isMemorySection(section: com.olbyine.music.data.NeteaseWikiSection) =
        section.title.contains("回忆坐标") || section.entries.any { it.title.contains("第一次听") || it.text.contains("第一次听") }
    val hasValues = state.sections.any { section ->
        section.entries.any { entry ->
            (entry.title.contains("第一次听") || entry.text.contains("第一次听")) && entry.text.any(Char::isDigit)
        }
    }
    if (hasValues) return state.sections
    val values = listOfNotNull(
        memory?.firstListen?.let { com.olbyine.music.data.NeteaseWikiEntry("第一次听", it, null) },
        memory?.playCount?.let { com.olbyine.music.data.NeteaseWikiEntry("累计播放", it, null) },
    )
    val failure = memory?.debug?.takeIf { !it.startsWith("code=200") }
    if (values.isEmpty() && failure == null) return state.sections.filterNot(::isMemorySection)
    val entries = values.ifEmpty { listOf(com.olbyine.music.data.NeteaseWikiEntry("接口返回", failure.orEmpty(), null)) }
    val existing = state.sections.indexOfFirst(::isMemorySection)
    if (existing < 0) return listOf(com.olbyine.music.data.NeteaseWikiSection("回忆坐标", entries)) + state.sections
    val merged = state.sections.toMutableList()
    merged[existing] = com.olbyine.music.data.NeteaseWikiSection(merged[existing].title.ifBlank { "回忆坐标" }, entries)
    return merged
}

private fun wikiOpenEntry(
    entry: com.olbyine.music.data.NeteaseWikiEntry,
    client: com.olbyine.music.data.NeteaseClient,
    links: (com.olbyine.music.data.NeteaseTarget) -> Unit,
    scope: kotlinx.coroutines.CoroutineScope,
    onMissing: (String) -> Unit,
) {
    val direct = entry.target
    if (direct != null) {
        links(direct)
        return
    }
    val title = entry.title.trim().ifBlank { entry.text.trim() }
    if (title.isBlank()) return
    val artist = entry.text.trim().takeIf { it.isNotBlank() && it != title && !it.contains("相似") }
    val query = listOfNotNull(title, artist).joinToString(" ").trim().take(60)
    scope.launch {
        val songs = runCatching { client.search(query, 1) }.getOrNull()?.songs.orEmpty()
        val match = songs.firstOrNull { song ->
            val nameHit = song.title.contains(title, ignoreCase = true) || title.contains(song.title, ignoreCase = true)
            val artistHit = artist == null || song.artist.contains(artist, ignoreCase = true) || artist.contains(song.artist, ignoreCase = true)
            nameHit && artistHit
        } ?: songs.firstOrNull { song ->
            song.title.contains(title, ignoreCase = true) || title.contains(song.title, ignoreCase = true)
        }
        val target = match?.let { com.olbyine.music.data.NeteaseTarget.Song(it.id) }
        if (target != null) {
            links(target)
        } else {
            onMissing(title)
        }
    }
}

private fun splitWikiEntry(entry: com.olbyine.music.data.NeteaseWikiEntry): List<com.olbyine.music.data.NeteaseWikiEntry> {
    val source = entry.title.trim().ifBlank { entry.text.trim() }
    if (source.isEmpty()) return listOf(entry)
    val parts = source.split("、", "；", ";", "|", "｜", " / ").map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.size <= 1) return listOf(entry)
    return parts.map { part ->
        entry.copy(
            title = part,
            text = entry.text.trim().takeIf { it.isNotEmpty() && it != source }.orEmpty(),
        )
    }
}

private fun splitWikiSection(section: com.olbyine.music.data.NeteaseWikiSection): com.olbyine.music.data.NeteaseWikiSection {
    if (!section.title.contains("相似") && !section.title.contains("歌曲")) return section
    return section.copy(entries = section.entries.flatMap { if (it.target != null) listOf(it) else splitWikiEntry(it) })
}

@Composable
private fun WikiChip(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, onClick: () -> Unit) {
    if (miuixStyle() || couiStyle()) {
        VendorChip(text, false, icon = icon, enabled = enabled, onClick = onClick)
        return
    }
    val ink = MaterialTheme.colorScheme.onBackground
    Row(
        Modifier.height(34.dp).glassPlate(ink.copy(alpha = if (enabled) .12f else .05f), shape = CircleShape).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StyledIcon(icon, null, Modifier.size(15.dp), tint = ink.copy(alpha = if (enabled) .9f else .4f))
        Spacer(Modifier.width(5.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = ink.copy(alpha = if (enabled) .9f else .4f))
    }
}

private val WikiKinds = listOf(3 to "歌曲", 1 to "歌手", 2 to "专辑", 5 to "逐字歌词", 6 to "歌词翻译", 4 to "MV", 101 to "补充专辑", 103 to "补充 MV")

/** 审核状态：降了饱和度的语义色，深色底用浅一档、浅色底用深一档（原来是 iOS 高饱和蓝/橙/绿/红，跟封面抢眼）。 */
private fun wikiStatus(status: Int, dark: Boolean): Pair<String, Color> = when (status) {
    0 -> "待审核" to Color(0xFF8E8E93)
    1 -> "审核中" to if (dark) Color(0xFF8AB0E6) else Color(0xFF2F5E9E)
    4 -> "部分通过" to if (dark) Color(0xFFDDB36A) else Color(0xFF946200)
    5 -> "已通过" to if (dark) Color(0xFF7CC79C) else Color(0xFF237A4B)
    -5 -> "未采纳" to if (dark) Color(0xFFE59393) else Color(0xFFAD3D3D)
    else -> "状态 $status" to Color(0xFF8E8E93)
}

internal fun isContributors(title: String) = listOf("共建", "贡献", "编辑", "记录").any { title.contains(it) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WikiHistorySheet(client: NeteaseClient, songId: Long?, onDismiss: () -> Unit) {
    var songTab by rememberSaveable { mutableStateOf(songId != null) }
    if (songId != null && songTab) {
        val sections by produceState<List<com.olbyine.music.data.NeteaseWikiSection>?>(null, songId) {
            value = runCatching { client.songWiki(songId) }.getOrDefault(emptyList()).filter { isContributors(it.title) }
        }
        val colors = MaterialTheme.colorScheme
        GlassBottomSheet(onDismissRequest = onDismiss) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                Text("共建记录", style = MaterialTheme.typography.titleLarge, fontWeight = titleWeight(FontWeight.SemiBold))
                Spacer(Modifier.height(10.dp))
                PillTabs(listOf(true to "本曲共建", false to "我的共建"), songTab, { songTab = it }, contentPadding = PaddingValues(0.dp))
                Spacer(Modifier.height(10.dp))
                val list = sections
                when {
                    list == null -> Column(Modifier.fillMaxWidth()) { repeat(3) { SkeletonRow(avatar = true) } }
                    list.isEmpty() -> Text(
                        "网易云还没有公开这首歌的共建记录（或者还没有人参与共建）。可以点「参与百科共建」成为第一个共建者。",
                        Modifier.padding(vertical = 24.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                    else -> LazyColumn(overscrollEffect = pageOverscroll(), modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                        list.forEach { section ->
                            if (section.title.isNotBlank()) item(key = "title:${section.title}") { Overline(section.title, itemMotion().padding(top = 10.dp, bottom = 4.dp)) }
                            itemsIndexed(section.entries, key = { index, it -> "${section.title}:$index:${it.title}" }) { _, entry ->
                                Row(itemMotion().fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    UrlImage(entry.imageUrl, Modifier.size(38.dp).clip(CircleShape).background(colors.surfaceContainerHighest))
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        if (entry.title.isNotBlank()) Text(entry.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (entry.text.isNotBlank()) Text(entry.text, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.navigationBarsPadding().height(16.dp))
            }
        }
        return
    }
    MyWikiHistory(client, onDismiss, onSongTab = if (songId != null) ({ songTab = true }) else null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MyWikiHistory(client: NeteaseClient, onDismiss: () -> Unit, onSongTab: (() -> Unit)?) {
    var kind by rememberSaveable { mutableStateOf(3) }
    val rows = remember(kind) { mutableStateListOf<NeteaseWikiContribution>() }
    var total by remember(kind) { mutableStateOf(0) }
    var loading by remember(kind) { mutableStateOf(true) }
    var error by remember(kind) { mutableStateOf<String?>(null) }
    var page by remember(kind) { mutableStateOf(0) }
    val devote by produceState<Pair<Int, Int>?>(null) { value = client.wikiDevote() }
    LaunchedEffect(kind, page) {
        loading = true
        try {
            val (list, count) = client.wikiContributions(kind, rows.size)
            rows += list
            total = count
            error = null
        } catch (failure: Throwable) {
            if (failure is CancellationException) throw failure
            error = failure.message ?: "加载失败"
        }
        loading = false
    }
    val colors = MaterialTheme.colorScheme
    GlassBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Text("共建记录", style = MaterialTheme.typography.titleLarge, fontWeight = titleWeight(FontWeight.SemiBold))
            if (onSongTab != null) {
                Spacer(Modifier.height(10.dp))
                PillTabs(listOf(true to "本曲共建", false to "我的共建"), false, { if (it) onSongTab() }, contentPadding = PaddingValues(0.dp))
                Spacer(Modifier.height(6.dp))
            }
            Text(
                devote?.let { (count, shells) -> "累计贡献 $count 次 · 获得云贝 $shells" } ?: if (client.signedIn) "你在网易云音乐百科提交过的修改和审核结果" else "登录网易云后查看",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
        }
        PillTabs(WikiKinds, kind, { kind = it }, contentPadding = PaddingValues(horizontal = 20.dp))
        Spacer(Modifier.height(8.dp))
        LazyColumn(overscrollEffect = pageOverscroll(), modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 520.dp), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp)) {
            if (rows.isEmpty()) {
                if (loading) skeletonRows(5)
                else item(key = "state") {
                    if (error != null) LoadingOrError(false, error, { page++ }, itemMotion())
                    else Text("还没有这类贡献", itemMotion().fillMaxWidth().padding(28.dp), textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
                }
            }
            itemsIndexed(rows, key = { index, it -> "$kind:$index:${it.time}" }) { _, row ->
                val (label, tint) = wikiStatus(row.status, colors.background.luminance() < .5f)
                Row(itemMotion().fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(row.name.ifBlank { "（未命名）" }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(row.artists.takeIf(String::isNotBlank), row.time.takeIf { it > 0 }?.let { chatTime.format(Date(it)) }).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    Badge(label, color = tint, filled = true)
                }
            }
            if (rows.isNotEmpty() && rows.size < total) {
                item {
                    Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                        if (loading) OlbyineSpinner(Modifier.size(22.dp), strokeWidth = 2.dp)
                        else PillButton("加载更多", { page++ }, style = PillStyle.TONAL, height = 36.dp)
                    }
                }
            }
        }
        Spacer(Modifier.navigationBarsPadding().height(12.dp))
    }
}

@Composable
private fun FriendPicker(client: NeteaseClient, selected: MutableList<Long>, modifier: Modifier = Modifier) {
    val (friends, retry) = rememberLoad(Unit) {
        val recent = runCatching { client.messageThreads() }.getOrDefault(emptyList()).map { NeteaseFriend(it.userId, it.nickname, it.avatarUrl) }
        val follows = runCatching { client.follows() }.getOrDefault(emptyList())
        (recent + follows).distinctBy { it.userId }.filter { it.userId > 0 }
    }
    val list = friends.value.orEmpty()
    val colors = MaterialTheme.colorScheme
    LazyColumn(overscrollEffect = pageOverscroll(), modifier = modifier.fillMaxWidth().heightIn(max = 300.dp)) {
        if (list.isEmpty() && friends.loading) skeletonRows(4, avatar = true)
        else if (list.isEmpty()) item(key = "state") { LoadingOrError(false, friends.error ?: "还没有关注的人或私信", retry, itemMotion()) }
        itemsIndexed(list, key = { index, it -> "$index:${it.userId}" }) { _, friend ->
            val checked = friend.userId in selected
            LibraryListRow(
                itemMotion().fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { if (checked) selected.remove(friend.userId) else selected.add(friend.userId) },
                PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            ) {
                UrlImage(friend.avatarUrl, Modifier.size(40.dp).clip(CircleShape).background(colors.surfaceContainerHighest))
                Spacer(Modifier.width(12.dp))
                Text(friend.nickname, Modifier.weight(1f), style = libraryTitleStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                AnimatedTick(checked, NcmRed)
            }
        }
    }
}

private enum class ShareMode { CARD, FRIENDS, FEED }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ShareSongSheet(
    track: Track,
    lyricLine: String?,
    client: NeteaseClient,
    resolveId: suspend (Track) -> Long?,
    onMessage: (String) -> Unit,
    onDismiss: () -> Unit,
    soundCloud: com.olbyine.music.data.SoundCloudClient? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scId = track.id.takeIf { it.startsWith("sc:") }?.removePrefix("sc:")?.toLongOrNull()
    val songId by produceState<Long?>(null, track.id) { value = if (scId != null) null else runCatching { resolveId(track) }.getOrNull() }
    val scLink by produceState<String?>(null, scId) {
        value = scId?.let { id -> runCatching { soundCloud?.trackInfo(id)?.first?.permalink }.getOrNull()?.takeIf { it.startsWith("http") } }
    }
    val link = if (scId != null) scLink else songId?.let(client::songLink)
    val card by produceState<android.graphics.Bitmap?>(null, track.id, link, lyricLine) {
        value = withContext(Dispatchers.IO) { runCatching { ShareCard.render(context, track, listOfNotNull(lyricLine), link) }.getOrNull() }
    }
    var mode by remember { mutableStateOf(ShareMode.CARD) }
    var picked by remember { mutableStateOf(false) }
    LaunchedEffect(songId) { if (songId != null && client.signedIn && !picked) mode = ShareMode.FRIENDS }
    val me = client.account.value?.userId
    val officialText = if (scId != null) scLink?.let { "${track.title} - ${track.artist}  $it" }
        else songId?.let { id -> "分享${track.artist}的单曲《${track.title}》: https://music.163.com/song?id=$id" + (me?.let { "&userid=$it" } ?: "") + " (来自@网易云音乐)" }
    val selected = remember { mutableStateListOf<Long>() }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    GlassBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).pageVerticalScroll(rememberScrollState())) {
            Text("分享歌曲", style = MaterialTheme.typography.titleLarge, fontWeight = titleWeight(FontWeight.SemiBold))
            Text("${track.title} · ${track.artist}", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))
            val modes = buildList {
                if (client.signedIn && songId != null) {
                    add(ShareMode.FRIENDS to "网易云好友")
                    add(ShareMode.FEED to "网易云动态")
                }
                add(ShareMode.CARD to "链接与图片")
            }
            if (modes.size > 1) PillTabs(modes, mode, { picked = true; mode = it }, contentPadding = PaddingValues(0.dp))
            Spacer(Modifier.height(12.dp))
            when (mode) {
                ShareMode.CARD -> {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val bitmap = card
                        if (bitmap == null) {
                            Box(Modifier.fillMaxWidth(.62f).aspectRatio(.75f).clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                                OlbyineSpinner(Modifier.size(26.dp), strokeWidth = 2.5.dp)
                            }
                        } else {
                            Image(bitmap.asImageBitmap(), "分享卡片", Modifier.fillMaxWidth(.62f).aspectRatio(bitmap.width / bitmap.height.toFloat()).clip(RoundedCornerShape(18.dp)))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton("分享图片", {
                            card?.let { bitmap ->
                                scope.launch {
                                    val uri = withContext(Dispatchers.IO) { runCatching { ShareCard.save(context, bitmap, track.title) }.getOrNull() }
                                    if (uri == null) onMessage("图片保存失败") else runCatching {
                                        context.startActivity(
                                            Intent.createChooser(
                                                Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
                                                    .apply { link?.let { putExtra(Intent.EXTRA_TEXT, "${track.title} - ${track.artist} $it") } }
                                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                                                "分享歌曲",
                                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                }
                            }
                        }, icon = Icons.Rounded.Share, enabled = card != null, height = 40.dp)
                        PillButton("保存到相册", {
                            card?.let { bitmap ->
                                scope.launch {
                                    val uri = withContext(Dispatchers.IO) { runCatching { ShareCard.save(context, bitmap, track.title) }.getOrNull() }
                                    onMessage(if (uri != null) "已保存到 图片/Olbyine" else "保存失败")
                                }
                            }
                        }, icon = Icons.Rounded.Download, style = PillStyle.TONAL, enabled = card != null, height = 40.dp)
                        if (officialText != null) {
                            PillButton("分享链接", {
                                runCatching {
                                    context.startActivity(
                                        Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, officialText), "分享歌曲")
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            }, icon = Icons.Rounded.Link, style = PillStyle.TONAL, height = 40.dp)
                        }
                        if (link != null) {
                            PillButton("复制链接", {
                                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("歌曲链接", officialText ?: "${track.title} - ${track.artist} $link"))
                                onMessage("已复制歌曲链接")
                            }, icon = Icons.Rounded.ContentCopy, style = PillStyle.TONAL, height = 40.dp)
                        }
                    }
                    if (songId == null && scId == null) {
                        Spacer(Modifier.height(8.dp))
                        Text("没有在网易云找到这首歌，卡片里不带收听二维码", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    }
                }
                ShareMode.FRIENDS -> {
                    Text("以网易云官方歌曲卡片发送，对方在网易云里点开即可播放", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    FriendPicker(client, selected)
                    Spacer(Modifier.height(8.dp))
                    OlbyineTextField(note, { note = it }, "附言（可不填）")
                    Spacer(Modifier.height(10.dp))
                    PillButton("发送给 ${selected.size} 位好友", busyText = "发送中…".takeIf { busy }, onClick = {
                        val id = songId ?: return@PillButton
                        busy = true
                        scope.launch {
                            try {
                                client.shareSongToFriends(id, selected.toList(), note.trim())
                                onMessage("已分享给 ${selected.size} 位好友")
                                onDismiss()
                            } catch (failure: Throwable) {
                                if (failure is CancellationException) throw failure
                                onMessage(failure.message ?: "分享失败")
                            }
                            busy = false
                        }
                    }, icon = Icons.AutoMirrored.Rounded.Send, enabled = selected.isNotEmpty() && !busy, modifier = Modifier.fillMaxWidth())
                }
                ShareMode.FEED -> songId?.let { id -> EventComposer(client, null, songLocked = true, currentSongId = null, editing = null, onMessage = onMessage, onDone = onDismiss, initialSongId = id) }
            }
            Spacer(Modifier.navigationBarsPadding().height(16.dp))
        }
    }
}
