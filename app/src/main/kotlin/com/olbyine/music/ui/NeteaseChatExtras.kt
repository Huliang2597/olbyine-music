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
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Report
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.foundation.lazy.LazyColumn
import com.olbyine.music.data.NeteaseThread
import com.olbyine.music.data.NeteasePlaylistSummary

/** 私信备注名：网易云没有公开的备注接口，只存在本机。 */
internal object NeteaseRemarks {
    private const val PREFS = "netease_remarks"
    var revision by mutableStateOf(0)
        private set

    fun get(context: Context, userId: Long): String? {
        revision
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(userId.toString(), null)?.takeIf { it.isNotBlank() }
    }

    fun set(context: Context, userId: Long, name: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (name.isNullOrBlank()) remove(userId.toString()) else putString(userId.toString(), name.trim())
        }.apply()
        revision++
    }

    @Composable
    fun display(userId: Long, nickname: String): String {
        val context = LocalContext.current
        return get(context, userId) ?: nickname
    }
}

private enum class ChatMenuPage { MAIN, REMARK, CLEAR, BLOCK, REPORT }

private val ReportReasons = listOf("垃圾广告", "色情低俗", "辱骂攻击", "诈骗信息", "政治敏感", "冒充他人", "其他")

/** 私信右上角菜单：主页、关注、备注名、拉黑、举报、删除聊天。 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun ChatMenuSheet(client: NeteaseClient, thread: NeteaseThread, onDismiss: () -> Unit, onCleared: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val openProfile = LocalNeteaseProfile.current
    val toast: (String) -> Unit = { notice(context, it) }
    val blockPrefs = remember { context.getSharedPreferences("netease_blocked", Context.MODE_PRIVATE) }
    var page by remember { mutableStateOf(ChatMenuPage.MAIN) }
    var busy by remember { mutableStateOf(false) }
    var blocked by remember { mutableStateOf(blockPrefs.getBoolean(thread.userId.toString(), false)) }
    var remark by remember { mutableStateOf(NeteaseRemarks.get(context, thread.userId).orEmpty()) }
    var reason by remember { mutableStateOf(ReportReasons.first()) }
    val (profile, _) = rememberLoad(thread.userId) { client.userProfile(thread.userId) }
    var followed by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(profile.value) { profile.value?.let { if (followed == null) followed = it.followed } }
    fun run(action: suspend () -> Unit, done: String, after: () -> Unit = {}) {
        busy = true
        scope.launch {
            runCatching { action() }
                .onSuccess { toast(done); after() }
                .onFailure { if (it is CancellationException) throw it; toast(it.message ?: "操作失败") }
            busy = false
        }
    }
    GlassBottomSheet(onDismissRequest = onDismiss) {
        AnimatedContent(
            page,
            transitionSpec = {
                val deeper = targetState.ordinal > initialState.ordinal
                (slideInHorizontally { if (deeper) it / 3 else -it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { if (deeper) -it / 3 else it / 3 } + fadeOut())
            },
            label = "chatMenu",
        ) { current ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                when (current) {
                    ChatMenuPage.MAIN -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            UrlImage(thread.avatarUrl, Modifier.size(44.dp).clip(CircleShape).background(colors.surfaceContainerHighest))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(NeteaseRemarks.display(thread.userId, thread.nickname), style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (remark.isNotBlank()) Text("昵称：${thread.nickname}", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1)
                            }
                            val f = followed
                            AnimatedContent(f, label = "chatFollow") { state ->
                                if (state != null) PillButton(
                                    if (state) "已关注" else "关注",
                                    { run({ client.setFollowUser(thread.userId, !state) }, if (state) "已取消关注" else "已关注") { followed = !state } },
                                    style = if (state) PillStyle.TONAL else PillStyle.FILLED,
                                    enabled = !busy,
                                    height = 34.dp,
                                    horizontalPadding = 14.dp,
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        ChatMenuRow(Icons.Rounded.Person, "查看主页") { onDismiss(); openProfile?.invoke(thread.userId) }
                        ChatMenuRow(Icons.Rounded.Edit, "设置备注名", trailing = remark.ifBlank { null }) { page = ChatMenuPage.REMARK }
                        ChatMenuRow(Icons.Rounded.Block, if (blocked) "移出黑名单" else "加入黑名单") { page = ChatMenuPage.BLOCK }
                        ChatMenuRow(Icons.Rounded.Report, "举报") { page = ChatMenuPage.REPORT }
                        ChatMenuRow(Icons.Rounded.Delete, "删除聊天记录", danger = true) { page = ChatMenuPage.CLEAR }
                    }
                    ChatMenuPage.REMARK -> {
                        Text("设置备注名", style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold))
                        Spacer(Modifier.height(4.dp))
                        Text("备注只保存在这台手机上，网易云没有开放备注同步", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        Spacer(Modifier.height(10.dp))
                        OlbyineTextField(remark, { if (it.length <= 20) remark = it }, "给 ${thread.nickname} 起个备注")
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton("返回", { remark = NeteaseRemarks.get(context, thread.userId).orEmpty(); page = ChatMenuPage.MAIN }, style = PillStyle.TONAL, modifier = Modifier.weight(1f))
                            PillButton("保存", {
                                NeteaseRemarks.set(context, thread.userId, remark)
                                toast(if (remark.isBlank()) "已清除备注" else "备注已保存")
                                page = ChatMenuPage.MAIN
                            }, icon = Icons.Rounded.Check, modifier = Modifier.weight(1f))
                        }
                    }
                    ChatMenuPage.BLOCK -> {
                        Text(if (blocked) "把 ${thread.nickname} 移出黑名单？" else "把 ${thread.nickname} 加入黑名单？", style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold))
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (blocked) "移出后对方可以重新给你发私信、评论你的内容" else "拉黑后对方无法给你发私信，也不能评论你的动态和歌单",
                            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton("取消", { page = ChatMenuPage.MAIN }, style = PillStyle.TONAL, enabled = !busy, modifier = Modifier.weight(1f))
                            PillButton(if (blocked) "移出" else "拉黑", busyText = "处理中…".takeIf { busy }, onClick = {
                                val target = !blocked
                                run({ client.setBlocked(thread.userId, target) }, if (target) "已加入黑名单" else "已移出黑名单") {
                                    blocked = target
                                    blockPrefs.edit().putBoolean(thread.userId.toString(), target).apply()
                                    page = ChatMenuPage.MAIN
                                }
                            }, icon = Icons.Rounded.Block, enabled = !busy, modifier = Modifier.weight(1f))
                        }
                    }
                    ChatMenuPage.REPORT -> {
                        Text("举报 ${thread.nickname}", style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold))
                        Spacer(Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ReportReasons.forEach { item ->
                                val selected = item == reason
                                val bg by animateColorAsState(if (selected) destructiveColor().copy(alpha = .14f) else colors.onSurface.copy(alpha = .06f), label = "reportBg")
                                val ink by animateColorAsState(if (selected) destructiveColor() else colors.onSurface, label = "reportInk")
                                if (vendorSettings()) VendorChip(item, selected, subtle = true) { reason = item }
                                else Text(item, Modifier.glassPlate(bg, shape = RoundedCornerShape(50), live = false).clickable { reason = item }.padding(horizontal = 14.dp, vertical = 8.dp),
                                    style = MaterialTheme.typography.labelLarge, color = ink)
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton("取消", { page = ChatMenuPage.MAIN }, style = PillStyle.TONAL, enabled = !busy, modifier = Modifier.weight(1f))
                            PillButton("提交举报", busyText = "提交中…".takeIf { busy }, onClick = {
                                run({ client.reportUser(thread.userId, reason) }, "举报已提交") { onDismiss() }
                            }, icon = Icons.Rounded.Report, enabled = !busy, modifier = Modifier.weight(1f))
                        }
                    }
                    ChatMenuPage.CLEAR -> {
                        Text("删除和 ${thread.nickname} 的聊天记录？", style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold))
                        Spacer(Modifier.height(6.dp))
                        Text("只删除你这边的记录，对方仍能看到；删除后无法恢复", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton("取消", { page = ChatMenuPage.MAIN }, style = PillStyle.TONAL, enabled = !busy, modifier = Modifier.weight(1f))
                            PillButton("删除", busyText = "删除中…".takeIf { busy }, onClick = {
                                run({ client.deleteConversation(thread.userId) }, "聊天记录已删除") { onCleared(); onDismiss() }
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
private fun ChatMenuRow(icon: ImageVector, label: String, danger: Boolean = false, trailing: String? = null, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tint = if (danger) destructiveColor() else colors.onSurface
    LibraryListRow(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick),
        PaddingValues(horizontal = 8.dp, vertical = 13.dp),
    ) {
        StyledIcon(icon, null, Modifier.size(22.dp), tint = tint)
        Spacer(Modifier.width(14.dp))
        Text(label, Modifier.weight(1f), style = libraryTitleStyle(), color = tint)
        if (trailing != null) Text(trailing, style = librarySummaryStyle(), color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 私信输入框下的「+」面板。 */
@Composable
internal fun ChatPlusPanel(onMusic: () -> Unit, onCurrent: (() -> Unit)?, onTogether: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        PlusTile(Icons.Rounded.MusicNote, "音乐/资源", onMusic)
        if (onCurrent != null) PlusTile(Icons.Rounded.PlayArrow, "当前播放", onCurrent)
        PlusTile(Icons.Rounded.Headphones, "一起听", onTogether)
    }
}

@Composable
private fun PlusTile(icon: ImageVector, label: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.width(76.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(58.dp).clip(softCorner(18.dp)).background(colors.onSurface.copy(alpha = .07f)), contentAlignment = Alignment.Center) {
            StyledIcon(icon, label, Modifier.size(26.dp), tint = colors.onSurface)
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, maxLines = 1)
    }
}

private enum class ResourceTab(val label: String, val type: String) { SONG("单曲", "song"), PLAYLIST("歌单", "playlist"), ALBUM("专辑", "album") }

private class PickItem(val type: String, val id: Long, val title: String, val subtitle: String, val cover: String?, val round: Boolean = false)

/** 选一首歌 / 一个歌单 / 一张专辑发给对方。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ResourcePickerSheet(client: NeteaseClient, onDismiss: () -> Unit, onPick: (type: String, id: Long, title: String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var tab by remember { mutableStateOf(ResourceTab.SONG) }
    var keyword by remember { mutableStateOf("") }
    val results by produceState<List<PickItem>?>(null, keyword, tab) {
        val query = keyword.trim()
        value = null
        if (query.isNotEmpty()) delay(350)
        value = runCatching {
            when (tab) {
                ResourceTab.SONG -> if (query.isEmpty()) emptyList() else client.search(query, 1).songs.take(20).map {
                    PickItem("song", it.id, it.title, it.artists.joinToString(" / "), it.coverUrl?.replace("600y600", "120y120"))
                }
                ResourceTab.PLAYLIST -> (if (query.isEmpty()) client.playlists() else client.search(query, 1000).playlists).take(30).map { it.pick("playlist", "${it.trackCount} 首") }
                ResourceTab.ALBUM -> if (query.isEmpty()) emptyList() else client.search(query, 10).albums.take(20).map { it.pick("album", it.creator) }
            }
        }.getOrDefault(emptyList())
    }
    GlassBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().heightIn(min = 420.dp).padding(horizontal = 20.dp)) {
            Text("发送音乐", style = MaterialTheme.typography.titleLarge, fontWeight = titleWeight(FontWeight.SemiBold))
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ResourceTab.entries.forEach { item ->
                    val selected = item == tab
                    val bg by animateColorAsState(if (selected) controlAccent() else colors.onSurface.copy(alpha = .06f), label = "resTab")
                    val ink by animateColorAsState(if (selected) onControlAccent() else colors.onSurface, label = "resTabInk")
                    if (vendorSettings()) VendorChip(item.label, selected) { tab = item }
                    else Text(item.label, Modifier.glassPlate(bg, shape = RoundedCornerShape(50), live = false).clickable { tab = item }.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelLarge, color = ink)
                }
            }
            Spacer(Modifier.height(10.dp))
            OlbyineTextField(keyword, { keyword = it }, when (tab) { ResourceTab.SONG -> "搜索歌曲"; ResourceTab.PLAYLIST -> "搜索歌单（留空显示我的歌单）"; ResourceTab.ALBUM -> "搜索专辑" })
            Spacer(Modifier.height(8.dp))
            AnimatedContent(results, contentKey = { it == null }, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "resList") { list ->
                when {
                    list == null -> Box(Modifier.fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) { OlbyineSpinner(Modifier.size(24.dp), strokeWidth = 2.5.dp) }
                    list.isEmpty() -> Text(
                        if (keyword.isBlank()) "输入关键词搜索" else "没有找到结果",
                        Modifier.fillMaxWidth().padding(30.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                    )
                    else -> LazyColumn(overscrollEffect = pageOverscroll(), modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                        items(list, key = { "${it.type}${it.id}" }) { item ->
                            LibraryListRow(
                                Modifier.fillMaxWidth().animateItem().clip(RoundedCornerShape(12.dp)).clickable { onPick(item.type, item.id, item.title) },
                                PaddingValues(horizontal = 6.dp, vertical = 7.dp),
                            ) {
                                UrlImage(item.cover, Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)).background(colors.surfaceContainerHighest))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(item.title, style = libraryTitleStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (item.subtitle.isNotBlank()) Text(item.subtitle, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                StyledIcon(Icons.AutoMirrored.Rounded.Send, "发送", Modifier.size(18.dp), tint = colors.primary)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.navigationBarsPadding().height(16.dp))
        }
    }
}

private fun NeteasePlaylistSummary.pick(type: String, subtitle: String) =
    PickItem(type, id, name, subtitle, coverUrl?.let { if (it.contains("?")) it else "$it?param=120y120" })