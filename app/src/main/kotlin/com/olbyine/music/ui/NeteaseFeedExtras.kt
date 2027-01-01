package com.olbyine.music.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.NeteaseClient
import com.olbyine.music.data.NeteaseEvent
import com.olbyine.music.data.NeteaseFansGroup
import com.olbyine.music.data.NeteaseFriend
import com.olbyine.music.data.NeteaseSong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val EVENT_TEXT_LIMIT = 140
private const val EVENT_PIC_LIMIT = 9

/** 可见范围：网易云的 privacySetting 取值。 */
internal val EventPrivacy = listOf(
    Triple(0, "所有人可见", Icons.Rounded.Public),
    Triple(1, "我关注的人可见", Icons.Rounded.People),
    Triple(6, "互相关注可见", Icons.Rounded.Group),
    Triple(2, "仅自己可见", Icons.Rounded.Lock),
)

internal fun privacyLabel(value: Int) = EventPrivacy.firstOrNull { it.first == value }?.second ?: "所有人可见"

/** 发动态 / 编辑动态的面板。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EventComposerSheet(
    client: NeteaseClient,
    currentSongId: Long?,
    editing: NeteaseEvent?,
    onDismiss: () -> Unit,
    onPublished: () -> Unit,
) {
    val context = LocalContext.current
    GlassBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).pageVerticalScroll(rememberScrollState())) {
            Text(if (editing != null) "编辑动态" else "发动态", style = MaterialTheme.typography.titleLarge, fontWeight = titleWeight(FontWeight.SemiBold))
            Spacer(Modifier.height(12.dp))
            EventComposer(
                client = client,
                initialSong = editing?.song,
                songLocked = false,
                currentSongId = currentSongId,
                editing = editing,
                onMessage = { message -> notice(context, message) },
                onDone = {
                    onPublished()
                    onDismiss()
                },
            )
            Spacer(Modifier.navigationBarsPadding().height(16.dp))
        }
    }
}

/**
 * 发动态的主体：文案 + 官方表情 / emoji + 表情包与配图 + 歌曲卡片 + 可见范围。
 * songLocked 时（从播放页分享进来）歌曲固定不可换。
 */
@Composable
internal fun EventComposer(
    client: NeteaseClient,
    initialSong: NeteaseSong?,
    songLocked: Boolean,
    currentSongId: Long?,
    editing: NeteaseEvent?,
    onMessage: (String) -> Unit,
    onDone: () -> Unit,
    initialSongId: Long? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    var song by remember { mutableStateOf(initialSong) }
    LaunchedEffect(initialSongId) {
        if (song == null && initialSongId != null) song = runCatching { client.song(initialSongId) }.getOrNull()
    }
    var text by remember { mutableStateOf(TextFieldValue(editing?.text.orEmpty(), TextRange(editing?.text?.length ?: 0))) }
    val pictures = remember { mutableStateListOf<String>().apply { editing?.pics?.take(EVENT_PIC_LIMIT)?.let { addAll(it) } } }
    var panel by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var privacy by remember { mutableStateOf(editing?.privacy ?: 0) }
    var privacyMenu by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val busy = status != null
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(EVENT_PIC_LIMIT),
    ) { uris -> uris.map(Uri::toString).filter { it !in pictures }.take(EVENT_PIC_LIMIT - pictures.size).let(pictures::addAll) }
    val insert: (String) -> Unit = { code ->
        val value = text
        if (value.text.length + code.length <= EVENT_TEXT_LIMIT) {
            val at = value.selection.start.coerceIn(0, value.text.length)
            val end = value.selection.end.coerceIn(at, value.text.length)
            text = TextFieldValue(value.text.substring(0, at) + code + value.text.substring(end), TextRange(at + code.length))
        }
    }
    Column(Modifier.fillMaxWidth().animateContentSize(spring(dampingRatio = .9f, stiffness = 380f))) {
        if (editing != null) {
            Text(
                "网易云没有公开的编辑接口：会先发一条新动态，再删掉原来那条，原动态的点赞和评论不会保留",
                Modifier.fillMaxWidth().clip(softCorner(12.dp)).background(colors.tertiaryContainer.copy(alpha = .5f)).padding(10.dp),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onTertiaryContainer,
            )
            Spacer(Modifier.height(10.dp))
        }
        val prompt = if (song != null) "说点什么，配上这首歌…" else "分享新鲜事…"
        if (miuixStyle()) {
            top.yukonga.miuix.kmp.basic.TextField(
                value = text, onValueChange = { if (it.text.length <= EVENT_TEXT_LIMIT) text = it },
                modifier = Modifier.fillMaxWidth(), minLines = 4, label = prompt, useLabelAsPlaceholder = true, enabled = !busy,
            )
        } else {
        // 需要 TextFieldValue 的光标位置在选区插入表情，COUI 的字符串重载无法同步该选区。
        val coui = couiStyle()
        val field = if (coui) com.itos.coui.textfield.CouiTextFieldDefaults.colors() else null
        val font = if (coui) com.itos.coui.textfield.CouiTextFieldDefaults.textStyle() else MaterialTheme.typography.bodyLarge
        val inset = if (coui) com.itos.coui.textfield.CouiTextFieldDefaults.contentPadding else PaddingValues(14.dp)
        Box(Modifier.fillMaxWidth().clip(softCorner(18.dp)).background(colors.onSurface.copy(alpha = .06f)).padding(inset)) {
            BasicTextField(
                value = text,
                onValueChange = { if (it.text.length <= EVENT_TEXT_LIMIT) text = it },
                modifier = Modifier.fillMaxWidth().heightIn(min = 84.dp),
                textStyle = font.copy(color = field?.text ?: colors.onSurface),
                cursorBrush = SolidColor(field?.cursor ?: controlAccent()),
                enabled = !busy,
                decorationBox = { inner ->
                    Box {
                        if (text.text.isEmpty()) Text(prompt, style = font, color = field?.placeholder ?: colors.onSurfaceVariant.copy(alpha = .7f))
                        inner()
                    }
                },
            )
        }
        }
        if (NeteaseEmoji.contains(text.text)) {
            Spacer(Modifier.height(6.dp))
            EmojiText("预览：" + text.text, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        Spacer(Modifier.height(10.dp))
        val attached = song
        if (attached != null) {
            Row(
                Modifier.fillMaxWidth().clip(softCorner(14.dp)).background(colors.onSurface.copy(alpha = .05f)).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(48.dp)) {
                    UrlImage(attached.coverUrl?.replace("600y600", "160y160"), Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(colors.surfaceContainerHighest))
                    Box(Modifier.align(Alignment.Center).size(22.dp).clip(CircleShape).background(Color.Black.copy(alpha = .35f)), contentAlignment = Alignment.Center) {
                        StyledIcon(Icons.Rounded.PlayArrow, null, Modifier.size(15.dp), tint = Color.White)
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(attached.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(attached.artists.joinToString(" / "), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (songLocked) Badge("单曲", color = FeedRed, filled = true)
                else GhostIconButton(Icons.Rounded.Close, "移除歌曲", { song = null }, size = 34.dp, iconSize = 18.dp, enabled = !busy)
            }
        } else if (!songLocked) {
            SongPicker(client, currentSongId, searching, { searching = it }, onPick = { song = it; searching = false })
        }
        if (pictures.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(pictures.toList(), key = { it }) { uri ->
                    Box(Modifier.animateItem().size(84.dp)) {
                        StickerImage(uri, Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(colors.surfaceContainerHighest))
                        if (!busy) Box(
                            Modifier.align(Alignment.TopEnd).padding(4.dp).size(22.dp).clip(CircleShape).background(Color.Black.copy(alpha = .55f)).clickable { pictures.remove(uri) },
                            contentAlignment = Alignment.Center,
                        ) { StyledIcon(Icons.Rounded.Close, "移除", Modifier.size(14.dp), tint = Color.White) }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            GhostIconButton(
                if (panel) Icons.Rounded.Keyboard else Icons.Rounded.EmojiEmotions,
                if (panel) "收起表情" else "表情",
                { panel = !panel },
                size = 40.dp, iconSize = 22.dp, tint = if (panel) colors.primary else colors.onSurfaceVariant, enabled = !busy,
            )
            GhostIconButton(
                Icons.Rounded.AddPhotoAlternate,
                "添加图片",
                { picker.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                size = 40.dp, iconSize = 22.dp, tint = colors.onSurfaceVariant, enabled = !busy && pictures.size < EVENT_PIC_LIMIT,
            )
            Box {
                val current = EventPrivacy.firstOrNull { it.first == privacy } ?: EventPrivacy.first()
                Row(
                    Modifier.glassPlate(colors.onSurface.copy(alpha = .06f), shape = RoundedCornerShape(50), live = false).clickable(enabled = !busy) { privacyMenu = true }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StyledIcon(current.third, null, Modifier.size(15.dp), tint = colors.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    AnimatedContent(current.second, label = "privacyLabel") { Text(it, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant) }
                }
                if (couiStyle()) {
                    val backdrop = if (LocalPopupBlur.current) com.itos.coui.menu.rememberCouiWindowBackdrop() else null
                    com.itos.coui.menu.ProvideCouiMenuBackdrop(backdrop = backdrop) {
                        com.itos.coui.menu.Menu(
                            modifier = Modifier.couiPanelMask(com.itos.coui.menu.CouiMenuDefaults.shape, outerClip = true),
                            expanded = privacyMenu, onDismissRequest = { privacyMenu = false },
                            items = EventPrivacy.map { (id, label, icon) -> com.itos.coui.menu.CouiMenuItem(id, label, styledVector(icon), selected = id == privacy) },
                            onItemClick = { privacy = it.value; privacyMenu = false },
                        )
                    }
                } else OlbyineDropdownMenu(expanded = privacyMenu, onDismissRequest = { privacyMenu = false }) {
                    EventPrivacy.forEach { (value, label, icon) ->
                        GlassMenuItem(label, { privacy = value; privacyMenu = false }, icon = if (value == privacy && !iosLook()) Icons.Rounded.Check else icon,
                            selected = if (iosLook()) value == privacy else null)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text("${text.text.length}/$EVENT_TEXT_LIMIT", style = MaterialTheme.typography.labelSmall, color = if (text.text.length >= EVENT_TEXT_LIMIT) colors.error else colors.onSurfaceVariant)
        }
        AnimatedVisibility(
            panel && !busy,
            enter = expandVertically(spring(dampingRatio = .9f, stiffness = 420f)) + fadeIn(),
            exit = shrinkVertically(spring(dampingRatio = .9f, stiffness = 420f)) + fadeOut(),
        ) {
            EmojiPanel(insert, Modifier.padding(bottom = 6.dp), onSticker = { uri ->
                if (pictures.size < EVENT_PIC_LIMIT && uri !in pictures) pictures += uri
                else if (pictures.size >= EVENT_PIC_LIMIT) onMessage("最多 $EVENT_PIC_LIMIT 张图片")
            })
        }
        Spacer(Modifier.height(6.dp))
        PillButton(status ?: if (editing != null) "重新发布" else "发布", {
            if (busy) return@PillButton
            if (text.text.isBlank() && pictures.isEmpty() && song == null) {
                onMessage("写点什么再发布吧")
                return@PillButton
            }
            status = "准备发布…"
            scope.launch {
                try {
                    val uploaded = ArrayList<org.json.JSONObject>()
                    pictures.toList().forEachIndexed { index, uri ->
                        status = "上传图片 ${index + 1}/${pictures.size}…"
                        val bytes = withContext(Dispatchers.IO) { eventJpeg(context, uri) } ?: error("第 ${index + 1} 张图片读取失败")
                        uploaded += client.uploadEventPicture(bytes)
                    }
                    status = "发布中…"
                    client.publishEvent(text.text.trim(), song?.id, uploaded, privacy)
                    if (editing != null) {
                        status = "删除原动态…"
                        runCatching { client.deleteEvent(editing.id) }.onFailure { onMessage("新动态已发布，但原动态没删掉：${it.message}") }
                    }
                    onMessage(if (editing != null) "已重新发布" else "已发布到网易云动态")
                    onDone()
                } catch (failure: Throwable) {
                    if (failure is CancellationException) throw failure
                    onMessage(failure.message ?: "发布失败")
                }
                status = null
            }
        }, icon = Icons.AutoMirrored.Rounded.Send, enabled = !busy, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun SongPicker(client: NeteaseClient, currentSongId: Long?, open: Boolean, onOpen: (Boolean) -> Unit, onPick: (NeteaseSong) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var keyword by remember { mutableStateOf("") }
    val results by produceState<List<NeteaseSong>?>(emptyList(), keyword, open) {
        val query = keyword.trim()
        if (!open || query.isEmpty()) {
            value = emptyList()
            return@produceState
        }
        value = null
        delay(350)
        value = runCatching { client.search(query, 1).songs.take(8) }.getOrDefault(emptyList())
    }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(if (open) "收起" else "添加歌曲", { onOpen(!open) }, icon = Icons.Rounded.MusicNote, style = PillStyle.TONAL, height = 36.dp)
            if (currentSongId != null) PillButton("当前播放", {
                scope.launch { runCatching { client.song(currentSongId) }.getOrNull()?.let(onPick) }
            }, icon = Icons.Rounded.PlayArrow, style = PillStyle.TONAL, height = 36.dp)
        }
        AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(top = 8.dp)) {
                OlbyineTextField(keyword, { keyword = it }, "搜索网易云歌曲")
                val list = results
                if (list == null) Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) { OlbyineSpinner(Modifier.size(22.dp), strokeWidth = 2.dp) }
                else list.forEach { item ->
                    LibraryListRow(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPick(item) },
                        PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    ) {
                        UrlImage(item.coverUrl?.replace("600y600", "120y120"), Modifier.size(38.dp).clip(RoundedCornerShape(8.dp)).background(colors.surfaceContainerHighest))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(item.artists.joinToString(" / "), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

/** 动态配图转 JPEG：本地图片、表情包、网络图片都行；长边压到 2048 以内。 */
internal fun eventJpeg(context: Context, uri: String): ByteArray? = runCatching {
    val source = if (uri.startsWith("http")) {
        val file = remoteArtworkFile(uri) ?: return null
        android.graphics.ImageDecoder.createSource(file)
    } else android.graphics.ImageDecoder.createSource(context.contentResolver, Uri.parse(uri))
    val bitmap = android.graphics.ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
        val scale = (2048f / maxOf(info.size.width, info.size.height).coerceAtLeast(1)).coerceAtMost(1f)
        decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
    }
    val flat = android.graphics.Bitmap.createBitmap(bitmap.width, bitmap.height, android.graphics.Bitmap.Config.ARGB_8888).also { out ->
        android.graphics.Canvas(out).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(bitmap, 0f, 0f, null) }
    }
    java.io.ByteArrayOutputStream().use { stream ->
        flat.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, stream)
        stream.toByteArray()
    }
}.getOrNull()

private enum class MenuPage { MAIN, FORWARD, PRIVACY, DELETE }

/** 动态的「更多」菜单：分享、转发、复制链接、编辑、可见范围、删除、下一首播放。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun EventMenuSheet(
    client: NeteaseClient,
    event: NeteaseEvent,
    mine: Boolean,
    privacy: Int,
    onDismiss: () -> Unit,
    onDeleted: () -> Unit,
    onPrivacy: (Int) -> Unit,
    onEdit: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val actions = LocalTrackActions.current
    val colors = MaterialTheme.colorScheme
    var page by remember { mutableStateOf(MenuPage.MAIN) }
    var busy by remember { mutableStateOf(false) }
    var forward by remember { mutableStateOf("") }
    val toast: (String) -> Unit = { notice(context, it) }
    val link = client.eventLink(event)
    GlassBottomSheet(onDismissRequest = onDismiss) {
        AnimatedContent(
            page,
            transitionSpec = {
                val forwardDir = targetState.ordinal > initialState.ordinal
                (slideInHorizontally { if (forwardDir) it / 3 else -it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { if (forwardDir) -it / 3 else it / 3 } + fadeOut())
            },
            label = "eventMenu",
        ) { current ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                when (current) {
                    MenuPage.MAIN -> {
                        Text("分享", style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold))
                        Spacer(Modifier.height(12.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (!mine) MenuTile(Icons.Rounded.Repeat, "转发到动态") { page = MenuPage.FORWARD }
                            MenuTile(Icons.Rounded.Link, "复制链接") {
                                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("动态链接", link))
                                toast("已复制动态链接")
                                onDismiss()
                            }
                            MenuTile(Icons.Rounded.Share, "其他应用") {
                                val body = listOfNotNull(
                                    "${event.user.nickname} 的动态",
                                    event.text.takeIf { it.isNotBlank() }?.let(NeteaseEmoji::render),
                                    event.song?.let { "♪ ${it.title} - ${it.artists.joinToString(" / ")}" },
                                    link,
                                ).joinToString("\n")
                                runCatching {
                                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body), "分享动态").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                                onDismiss()
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.onSurface.copy(alpha = .08f)))
                        Spacer(Modifier.height(16.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (mine) {
                                MenuTile(Icons.Rounded.Edit, "编辑") { onEdit(); onDismiss() }
                                MenuTile(Icons.Rounded.Lock, "权限设置") { page = MenuPage.PRIVACY }
                                MenuTile(Icons.Rounded.Delete, "删除", danger = true) { page = MenuPage.DELETE }
                            }
                            event.song?.let { song ->
                                MenuTile(Icons.AutoMirrored.Rounded.PlaylistPlay, "下一首播放") {
                                    actions?.playNext?.invoke(song.toTrack())
                                    toast("已添加到下一首播放")
                                    onDismiss()
                                }
                            }
                        }
                    }
                    MenuPage.FORWARD -> {
                        Text("转发到我的动态", style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold))
                        Spacer(Modifier.height(10.dp))
                        OlbyineTextField(forward, { if (it.length <= EVENT_TEXT_LIMIT) forward = it }, "说点什么（可不填）", minLines = 2)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton("返回", { page = MenuPage.MAIN }, style = PillStyle.TONAL, enabled = !busy, modifier = Modifier.weight(1f))
                            PillButton("转发", busyText = "转发中…".takeIf { busy }, onClick = {
                                busy = true
                                scope.launch {
                                    runCatching { client.forwardEvent(event, forward.trim().ifEmpty { "转发" }) }
                                        .onSuccess { toast("已转发"); onDismiss() }
                                        .onFailure { if (it is CancellationException) throw it; toast(it.message ?: "转发失败") }
                                    busy = false
                                }
                            }, icon = Icons.Rounded.Repeat, enabled = !busy, modifier = Modifier.weight(1f))
                        }
                    }
                    MenuPage.PRIVACY -> {
                        Text("谁可以看", style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold))
                        Spacer(Modifier.height(8.dp))
                        EventPrivacy.forEach { (value, label, icon) ->
                            val selected = value == privacy
                            val marked = selected && !iosLook()
                            LibraryListRow(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                    .background(if (marked) colors.primary.copy(alpha = .10f) else Color.Transparent)
                                    .clickable(enabled = !busy) {
                                        if (selected) { page = MenuPage.MAIN; return@clickable }
                                        busy = true
                                        scope.launch {
                                            runCatching { client.setEventPrivacy(event.id, value) }
                                                .onSuccess { onPrivacy(value); toast("已改为「$label」"); onDismiss() }
                                                .onFailure { if (it is CancellationException) throw it; toast(it.message ?: "修改失败") }
                                            busy = false
                                        }
                                    },
                                PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                            ) {
                                StyledIcon(icon, null, Modifier.size(20.dp), tint = if (marked) colors.primary else colors.onSurfaceVariant)
                                Spacer(Modifier.width(12.dp))
                                Text(label, Modifier.weight(1f), style = libraryTitleStyle(), color = if (marked) colors.primary else colors.onSurface)
                                if (miuixStyle()) MiuixRadioMark(selected)
                                else if (couiStyle()) CouiRadioMark(selected)
                                else if (iosLook()) IosCheckMark(selected)
                                else AnimatedTick(selected, colors.primary)
                            }
                        }
                    }
                    MenuPage.DELETE -> {
                        Text("删除这条动态？", style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold))
                        Spacer(Modifier.height(6.dp))
                        Text("删除后无法恢复，点赞和评论也会一起消失", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton("取消", { page = MenuPage.MAIN }, style = PillStyle.TONAL, enabled = !busy, modifier = Modifier.weight(1f))
                            PillButton("删除", busyText = "删除中…".takeIf { busy }, onClick = {
                                busy = true
                                scope.launch {
                                    runCatching { client.deleteEvent(event.id) }
                                        .onSuccess { onDeleted(); toast("已删除"); onDismiss() }
                                        .onFailure { if (it is CancellationException) throw it; toast(it.message ?: "删除失败") }
                                    busy = false
                                }
                            }, icon = Icons.Rounded.Delete, enabled = !busy, modifier = Modifier.weight(1f))
                        }
                    }
                }
                Spacer(Modifier.navigationBarsPadding().height(20.dp))
            }
        }
    }
}

@Composable
private fun MenuTile(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.width(68.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(54.dp).glassPlate(colors.onSurface.copy(alpha = .07f), shape = CircleShape, live = false), contentAlignment = Alignment.Center) {
            StyledIcon(icon, label, Modifier.size(24.dp), tint = if (danger) destructiveColor() else colors.onSurface)
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (danger) destructiveColor() else colors.onSurface, maxLines = 1, textAlign = TextAlign.Center)
    }
}

internal enum class FeedFilter(val label: String) { ALL("全部"), ARTIST("音乐人"), FRIEND("朋友") }

/** 动态页顶部：乐迷团入口 + 在线好友 + 「我的关注」筛选 + 发动态。 */
@Composable
internal fun FeedHeader(
    client: NeteaseClient,
    newPosters: Set<Long>,
    posters: List<Pair<NeteaseFriend, Long>>,
    filter: FeedFilter,
    onFilter: (FeedFilter) -> Unit,
    onCompose: () -> Unit,
    onFans: () -> Unit,
    onUser: (Long) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val (contacts, _) = rememberLoad(client.signedIn) { client.onlineFriends() }
    // 状态逐个补：头像先出来，查到状态的人再挪到前面
    val statuses = remember { androidx.compose.runtime.mutableStateMapOf<Long, String>() }
    val candidates = remember(contacts.value, posters, newPosters) {
        val merged = LinkedHashMap<Long, Pair<NeteaseFriend, Long>>()
        (posters + contacts.value.orEmpty()).forEach { (friend, time) ->
            val old = merged[friend.userId]
            merged[friend.userId] = if (old == null) friend to time else (if (old.first.avatarUrl.isNullOrBlank()) friend else old.first) to maxOf(old.second, time)
        }
        merged.values.sortedWith(
            compareByDescending<Pair<NeteaseFriend, Long>> { it.first.userId in newPosters }.thenByDescending { it.second },
        ).take(30)
    }
    val people = remember(candidates, statuses.size) { candidates.sortedByDescending { it.first.userId in statuses } }
    LaunchedEffect(candidates.map { it.first.userId }.toSet()) {
        val gate = kotlinx.coroutines.sync.Semaphore(6)
        kotlinx.coroutines.coroutineScope {
            candidates.map { it.first.userId }.filter { it !in statuses }.forEach { uid ->
                launch { gate.acquire(); try { client.userStatus(uid)?.let { statuses[uid] = it } } finally { gate.release() } }
            }
        }
    }
    val now = remember { System.currentTimeMillis() }
    Column(Modifier.fillMaxWidth().animateContentSize(spring(dampingRatio = .9f, stiffness = 380f))) {
        LazyRow(contentPadding = PaddingValues(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            item(key = "fans") {
                Column(Modifier.width(64.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onFans), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.size(58.dp).clip(CircleShape)
                            .background(Brush.linearGradient(listOf(Color(0xFFF06BA8), Color(0xFFB45CF2)))),
                        contentAlignment = Alignment.Center,
                    ) { Text("乐迷\n团", color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }
                    Spacer(Modifier.height(6.dp))
                    Text("乐迷团", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
            if (people.isEmpty() && contacts.loading) items(4, key = { "sk$it" }) {
                Column(Modifier.width(64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(58.dp).clip(CircleShape).background(colors.onSurface.copy(alpha = .07f)))
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.size(40.dp, 10.dp).clip(RoundedCornerShape(5.dp)).background(colors.onSurface.copy(alpha = .07f)))
                }
            }
            items(people, key = { "on${it.first.userId}" }) { (friend, active) ->
                val fresh = friend.userId in newPosters
                val status = statuses[friend.userId]
                val chip = when {
                    status != null -> ChipInfo(status, Color(0xFF2EA44F))
                    fresh -> ChipInfo("新动态", FeedRed)
                    else -> activeLabel(active, now)?.let { ChipInfo(it, null) }
                }
                OnlineAvatar(friend, chip, fresh, Modifier.animateItem()) { onUser(friend.userId) }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("我的关注", style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold))
            Spacer(Modifier.weight(1f))
            FeedFilter.entries.forEach { item ->
                val selected = item == filter
                val ink by animateColorAsState(if (selected) colors.onSurface else colors.onSurfaceVariant.copy(alpha = .7f), label = "feedFilter")
                if (vendorSettings()) VendorChip(item.label, selected, Modifier.padding(start = 6.dp), subtle = true) { onFilter(item) }
                else Text(
                    item.label,
                    Modifier.clip(RoundedCornerShape(50)).clickable { onFilter(item) }.padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = ink,
                )
            }
            Spacer(Modifier.width(6.dp))
            Box(Modifier.size(34.dp).glassPlate(FeedRed, shape = CircleShape, accent = FeedRed).clickable(onClick = onCompose), contentAlignment = Alignment.Center) {
                StyledIcon(androidx.compose.material.icons.Icons.Rounded.Edit, "发动态", Modifier.size(17.dp), tint = Color.White)
            }
        }
    }
}

private class ChipInfo(val text: String, val tint: Color?)

/** 最后活跃时间（最近私信 / 最新动态），一周内才显示。 */
private fun activeLabel(time: Long, now: Long): String? {
    if (time <= 0L) return null
    val minutes = (now - time).coerceAtLeast(0L) / 60_000L
    return when {
        minutes < 5 -> "刚刚"
        minutes < 60 -> "${minutes}分钟"
        minutes < 24 * 60 -> "${minutes / 60}小时"
        minutes < 7 * 24 * 60 -> "${minutes / (24 * 60)}天"
        else -> null
    }
}

@Composable
private fun OnlineAvatar(friend: NeteaseFriend, chip: ChipInfo?, fresh: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.width(64.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp)) {
            val ring = chip?.tint ?: Color.Transparent
            val ringColor by animateColorAsState(ring.copy(alpha = if (chip?.tint != null) .85f else 0f), label = "onlineRing")
            Box(
                Modifier.align(Alignment.TopCenter).size(58.dp).clip(CircleShape).border(2.dp, ringColor, CircleShape).padding(3.dp)
                    .clip(CircleShape).background(colors.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Text(friend.nickname.take(1), style = MaterialTheme.typography.titleMedium, color = colors.onSurfaceVariant)
                UrlImage(friend.avatarUrl?.let { if (it.contains("?")) it else "$it?param=120y120" }, Modifier.fillMaxSize().clip(CircleShape))
            }
            if (fresh) Box(Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 3.dp).size(12.dp).clip(CircleShape).background(colors.background).padding(2.dp).clip(CircleShape).background(FeedRed))
            androidx.compose.animation.AnimatedContent(
                chip,
                Modifier.align(Alignment.BottomCenter),
                transitionSpec = { (fadeIn() + scaleIn(initialScale = .7f)) togetherWith fadeOut() },
                contentKey = { it?.text },
                label = "onlineChip",
            ) { info ->
                if (info != null) {
                    val tint = info.tint ?: colors.onSurfaceVariant
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).background(colors.background)
                            .border(1.dp, tint.copy(alpha = .45f), RoundedCornerShape(50)).padding(horizontal = 5.dp, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (info.tint != null) {
                            Box(Modifier.size(5.dp).clip(CircleShape).background(tint))
                            Spacer(Modifier.width(3.dp))
                        }
                        Text(info.text.take(4), style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(friend.nickname, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 乐迷团：我加入的团 → 团里的推荐笔记。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FansGroupSheet(client: NeteaseClient, onDismiss: () -> Unit, onPictures: (List<String>, Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var open by remember { mutableStateOf<NeteaseFansGroup?>(null) }
    val (groups, retry) = rememberLoad(Unit) { client.fansGroups() }
    GlassBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        AnimatedContent(
            open,
            transitionSpec = {
                val deeper = targetState != null
                (slideInHorizontally { if (deeper) it / 3 else -it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { if (deeper) -it / 3 else it / 3 } + fadeOut())
            },
            label = "fansGroup",
        ) { group ->
            Column(Modifier.fillMaxWidth().heightIn(min = 320.dp).padding(horizontal = 20.dp).pageVerticalScroll(rememberScrollState())) {
                if (group == null) {
                    Text("我的乐迷团", style = MaterialTheme.typography.titleLarge, fontWeight = titleWeight(FontWeight.SemiBold))
                    Spacer(Modifier.height(10.dp))
                    val list = groups.value.orEmpty()
                    when {
                        list.isEmpty() && groups.loading -> Box(Modifier.fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) { OlbyineSpinner(Modifier.size(26.dp), strokeWidth = 2.5.dp) }
                        list.isEmpty() -> LoadingOrError(false, groups.error ?: "还没有加入乐迷团，去歌手主页加入后会显示在这里", retry)
                        else -> list.forEach { item ->
                            LibraryListRow(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { open = item },
                                PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                            ) {
                                UrlImage(item.avatarUrl?.let { if (it.contains("?")) it else "$it?param=120y120" }, Modifier.size(50.dp).clip(CircleShape).background(colors.surfaceContainerHighest))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(item.name.ifBlank { "乐迷团" }, style = libraryTitleStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (item.note.isNotBlank()) Text(item.note, style = librarySummaryStyle(), color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (item.level.isNotBlank()) Badge(item.level, color = Color(0xFFB45CF2), filled = true)
                            }
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GhostIconButton(androidx.compose.material.icons.Icons.AutoMirrored.Rounded.ArrowBack, "返回", { open = null }, size = 38.dp, iconSize = 20.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(group.name.ifBlank { "乐迷团" }, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = titleWeight(FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (group.level.isNotBlank()) Badge(group.level, color = Color(0xFFB45CF2), filled = true)
                    }
                    Spacer(Modifier.height(10.dp))
                    val (notes, retryNotes) = rememberLoad(group.id) { client.fansGroupNotes(group.id) }
                    val list = notes.value.orEmpty()
                    when {
                        list.isEmpty() && notes.loading -> Box(Modifier.fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) { OlbyineSpinner(Modifier.size(26.dp), strokeWidth = 2.5.dp) }
                        list.isEmpty() -> LoadingOrError(false, notes.error ?: "这个乐迷团还没有推荐笔记", retryNotes)
                        else -> list.forEach { note ->
                            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(softCorner(18.dp)).background(colors.onSurface.copy(alpha = .05f)).padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    UrlImage(note.avatarUrl, Modifier.size(30.dp).clip(CircleShape).background(colors.surfaceContainerHighest))
                                    Spacer(Modifier.width(8.dp))
                                    Text(note.nickname, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (note.likes > 0) Text("${note.likes} 赞", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                                }
                                if (note.text.isNotBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    EmojiText(note.text, style = MaterialTheme.typography.bodyMedium, maxLines = 10, overflow = TextOverflow.Ellipsis)
                                }
                                if (note.pics.isNotEmpty()) {
                                    Spacer(Modifier.height(8.dp))
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(note.pics.size) { index ->
                                            UrlImage(
                                                note.pics[index].let { if (it.contains("?")) it else "$it?param=300y300" },
                                                Modifier.size(96.dp).clip(RoundedCornerShape(10.dp)).background(colors.surfaceContainerHighest).clickable { onPictures(note.pics, index) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.navigationBarsPadding().height(16.dp))
            }
        }
    }
}

private val FeedRed = Color(0xFFE5303C)
