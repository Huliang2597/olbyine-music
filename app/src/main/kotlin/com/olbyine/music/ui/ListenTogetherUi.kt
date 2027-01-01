package com.olbyine.music.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.olbyine.music.data.ListenTogetherController
import com.olbyine.music.data.ListenTogetherState
import com.olbyine.music.data.MultiRoomMessage
import com.olbyine.music.data.NeteaseSong
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal val LocalListenTogether = staticCompositionLocalOf<ListenTogetherController?> { null }

@Composable
internal fun ListenTogetherHost(controller: ListenTogetherController, content: @Composable () -> Unit) {
    val state by controller.state.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var invitation by rememberSaveable { mutableStateOf("") }
    var publicRoom by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable(state.room?.roomId) { mutableStateOf("") }
    CompositionLocalProvider(LocalListenTogether provides controller) {
        content()
        when (state.panel) {
            "setup" -> ListenTogetherSetupDialog(
                controller = controller,
                state = state,
                query = query,
                onQueryChange = { query = it },
                invitation = invitation,
                onInvitationChange = { invitation = it },
                publicRoom = publicRoom,
                onPublicRoomChange = { publicRoom = it },
            )
            "room" -> ListenTogetherRoomDialog(controller, state)
            "recommend" -> ListenTogetherRecommendDialog(controller, state, query, { query = it })
            "chat" -> ListenTogetherChatDialog(controller, state, draft, { draft = it })
            "members" -> ListenTogetherMembersDialog(controller, state)
            "invite" -> ListenTogetherInviteDialog(controller, state)
        }
        state.invitationError?.let { error ->
            GlassDialog(
                onDismissRequest = controller::dismissInvitationError,
                title = "一起听邀请",
                confirmButton = {
                    val dismiss = LocalGlassDialogDismiss.current ?: controller::dismissInvitationError
                    GlassTextButton(onClick = dismiss) { Text("知道了") }
                },
                text = { Text(listenTogetherErrorText(error)) },
            )
        }
        val pending = state.pendingTrack
        if (pending != null) {
            GlassDialog(
                onDismissRequest = controller::dismissPending,
                title = if (state.pendingNetease) "推这首歌？" else "播放需要退出房间？",
                confirmButton = {
                    GlassTextButton(onClick = controller::confirmPending, enabled = !state.busy) {
                        Text(if (state.pendingNetease) "确认推歌" else "退出并播放")
                    }
                },
                dismissButton = {
                    val dismiss = LocalGlassDialogDismiss.current ?: controller::dismissPending
                    GlassTextButton(onClick = dismiss, enabled = !state.busy) { Text("取消") }
                },
                text = {
                    ListenTogetherScrollBody {
                        Text(pending.title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Text(pending.artist, style = MaterialTheme.typography.bodySmall)
                        Text(
                            if (state.pendingNetease) "将这首歌推荐给房间里的听友，保持一起听。"
                            else "这首歌无法在当前房间一起播放。确认后先退出房间，再播放所选歌曲。",
                        )
                        ListenTogetherStatus(state)
                    }
                },
            )
        }
    }
}

@Composable
internal fun ListenTogetherPlayerStrip() {
    val controller = LocalListenTogether.current ?: return
    val state by controller.state.collectAsStateWithLifecycle()
    val room = state.room
    if (room == null && !state.matching) return
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().excludeFromSheetGestures().padding(top = 4.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val members = room?.members.orEmpty().take(5)
            if (members.isEmpty()) {
                Box(Modifier.size(46.dp).glassPlate(colors.onSurface.copy(alpha = .07f), shape = CircleShape)
                    .clickable { controller.showPanel(if (room == null) "setup" else "room") }
                    .semantics { contentDescription = "一起听房间功能" }, contentAlignment = Alignment.Center) {
                    if (state.matching) OlbyineSpinner(Modifier.size(22.dp), strokeWidth = 2.dp)
                    else StyledIcon(Icons.Rounded.Headphones, null, Modifier.size(22.dp))
                }
            } else members.forEach { member ->
                Box(Modifier.size(46.dp).clip(CircleShape).clickable { controller.showPanel("room") }
                    .padding(2.dp).semantics { contentDescription = "打开一起听功能，${member.nickname}" }) {
                    ListenTogetherAvatar(member.avatar, member.nickname, 42.dp)
                }
            }
        }
        val song = room?.playback?.song
        val recommender = room?.members?.firstOrNull { it.uid == song?.songRcmdUid }?.nickname
        Text(
            when {
                state.matching -> "正在寻找房间 · 点击查看"
                song?.songRcmdUid == "0" -> "正在一起听 · 系统推荐"
                !recommender.isNullOrBlank() -> "正在一起听 $recommender 推荐的歌"
                else -> "${room?.onlineCount?.let { "$it 人" }.orEmpty()}一起听"
            },
            Modifier.clickable { controller.showPanel(if (room == null) "setup" else "room") },
            style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ListenTogetherRoomDialog(controller: ListenTogetherController, state: ListenTogetherState) {
    val room = state.room ?: return
    val context = LocalContext.current
    var leaveRequested by rememberSaveable(room.roomId) { mutableStateOf(false) }
    val ready = !state.busy && !state.matching
    ListenTogetherDialog("一起听", { controller.showPanel(null) }) {
        Text("${room.onlineCount?.let { "$it 人一起听 · " }.orEmpty()}${room.roomTypeLabel}", style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            room.members.take(5).forEach { member -> ListenTogetherAvatar(member.avatar, member.nickname, 38.dp) }
        }
        ListenTogetherStatus(state)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("赞 ${room.playback?.likeCount ?: 0}", controller::like, Modifier.weight(1f), icon = Icons.Rounded.ThumbUp,
                style = PillStyle.TONAL, enabled = ready && room.playback?.song != null)
            PillButton("聊聊", { controller.showPanel("chat") }, Modifier.weight(1f), icon = Icons.Rounded.ChatBubbleOutline,
                style = PillStyle.TONAL, enabled = !state.matching)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("房间成员", { controller.showPanel("members") }, Modifier.weight(1f), icon = Icons.Rounded.Group, style = PillStyle.TONAL)
            PillButton("私信邀请", { controller.showPanel("invite") }, Modifier.weight(1f), icon = Icons.Rounded.MailOutline, style = PillStyle.TONAL)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("立即同步", controller::sync, Modifier.weight(1f), icon = Icons.Rounded.Sync, style = PillStyle.TONAL, enabled = ready)
            PillButton("下一首", controller::next, Modifier.weight(1f), icon = Icons.Rounded.SkipNext, style = PillStyle.TONAL, enabled = ready && room.playback?.song != null)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("复制邀请", { copyListenTogetherInvitation(context, controller) }, Modifier.weight(1f), icon = Icons.Rounded.ContentCopy, style = PillStyle.OUTLINED)
            PillButton("重新匹配", { controller.showPanel("setup") }, Modifier.weight(1f), icon = Icons.Rounded.Refresh, style = PillStyle.OUTLINED, enabled = ready)
        }
        PillButton("离开房间", { leaveRequested = true }, Modifier.fillMaxWidth(), icon = Icons.AutoMirrored.Rounded.Logout,
            style = PillStyle.OUTLINED, enabled = ready)
    }
    if (leaveRequested) GlassDialog(
        onDismissRequest = { leaveRequested = false }, title = "离开一起听？",
        confirmButton = { GlassTextButton(onClick = { leaveRequested = false; controller.leave() }, enabled = ready) { Text("离开房间") } },
        dismissButton = { val dismiss = LocalGlassDialogDismiss.current ?: { leaveRequested = false }; GlassTextButton(onClick = dismiss) { Text("继续一起听") } },
        text = { Text("离开后将停止与房间同步。") },
    )
}

@Composable
private fun ListenTogetherRecommendDialog(controller: ListenTogetherController, state: ListenTogetherState, query: String, onQueryChange: (String) -> Unit) {
    ListenTogetherDialog("推荐歌曲", { controller.showPanel(null) }) {
        GlassTextField(query, { onQueryChange(it); controller.search(it) }, "搜索歌曲或歌手", maxLines = 1)
        if (state.searching) ListenTogetherLoading("正在搜索")
        if (!state.searching && query.isNotBlank() && state.searchResults.isEmpty()) Text("没有找到歌曲，换个关键词试试。", style = MaterialTheme.typography.bodySmall)
        LazyColumn(overscrollEffect = pageOverscroll(), modifier = Modifier.fillMaxWidth().heightIn(max = listenTogetherListHeight(360.dp))) {
            itemsIndexed(state.searchResults, key = { index, song -> "recommend:$index:${song.id}" }) { _, song ->
                ListenTogetherSongRow(song, false, !state.busy && !song.unavailable) {
                    controller.showPanel(null)
                    controller.requestPlayback(song.toTrack()) {}
                }
            }
        }
        ListenTogetherStatus(state)
    }
}

@Composable
private fun ListenTogetherSetupDialog(
    controller: ListenTogetherController,
    state: ListenTogetherState,
    query: String,
    onQueryChange: (String) -> Unit,
    invitation: String,
    onInvitationChange: (String) -> Unit,
    publicRoom: Boolean,
    onPublicRoomChange: (Boolean) -> Unit,
) {
    val blocked = state.busy || state.matching
    var searched by rememberSaveable { mutableStateOf(false) }
    var previewInput by rememberSaveable { mutableStateOf("") }
    ListenTogetherDialog("一起听", { controller.showPanel(null) }) {
        Text("用喜欢的歌创建或匹配房间，也可以加入朋友的邀请。")
        ListenTogetherStatus(state)
        if (state.matching) {
            ListenTogetherSectionTitle("正在寻找房间")
            Text("正在使用你选定的歌曲寻找听友，关闭面板后仍可在播放页取消。", style = MaterialTheme.typography.bodySmall)
            PillButton("取消匹配", controller::cancelMatch, Modifier.fillMaxWidth(), style = PillStyle.TONAL, enabled = !state.busy)
        }
        state.room?.let { room ->
            ListenTogetherSectionTitle("当前房间")
            Text("${room.roomTypeLabel.ifBlank { "一起听房间" }} · ${room.onlineCount?.let { "$it 人在线" } ?: "正在获取人数"}", style = MaterialTheme.typography.bodySmall)
            GlassMenuItem("查看房间成员", { controller.showPanel("members") }, icon = Icons.Rounded.Group)
            GlassMenuItem("房间聊天", { controller.showPanel("chat") }, icon = Icons.Rounded.ChatBubbleOutline)
        }
        ListenTogetherSectionTitle("匹配用歌曲")
        Text("此选择只用于创建和匹配，切换正在播放的歌曲不会改变它。", style = MaterialTheme.typography.bodySmall)
        PillButton("使用正在播放的歌曲", { searched = false; controller.selectCurrentSong() }, Modifier.fillMaxWidth(),
            icon = Icons.Rounded.MusicNote, style = PillStyle.TONAL, enabled = !blocked && state.currentSongAvailable)
        Text(if (state.currentSongAvailable) "将当前网易云歌曲选为匹配用歌曲，再点击创建房间。" else "播放网易云在线歌曲后，可直接选用当前歌曲。",
            style = MaterialTheme.typography.bodySmall)
        state.selectedSong?.let { song -> ListenTogetherSongRow(song, selected = true, enabled = false, onClick = {}) }
            ?: Text("还没有选择歌曲", style = MaterialTheme.typography.bodyMedium)
        GlassTextField(query, { if (!blocked) { onQueryChange(it); searched = false } }, "搜索匹配用歌曲或歌手")
        PillButton("搜索", busyText = "搜索中…".takeIf { state.searching }, onClick = {
            searched = true
            controller.search(query.trim())
        }, modifier = Modifier.fillMaxWidth(), icon = Icons.Rounded.Search, style = PillStyle.TONAL,
            enabled = !blocked && !state.searching && query.isNotBlank())
        if (state.searching) ListenTogetherLoading("正在搜索歌曲")
        if (state.searchResults.isNotEmpty()) {
            LazyColumn(overscrollEffect = pageOverscroll(), modifier = Modifier.fillMaxWidth().heightIn(max = listenTogetherListHeight(220.dp))) {
                itemsIndexed(state.searchResults, key = { index, song -> "search:$index:${song.id}" }) { _, song ->
                    ListenTogetherSongRow(song, state.selectedSong?.id == song.id, !blocked && !song.unavailable) {
                        searched = false
                        controller.selectSong(song)
                    }
                }
            }
        } else if (searched && !state.searching && state.error == null) {
            Text("没有找到歌曲，换个关键词试试。", style = MaterialTheme.typography.bodySmall)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            GlassCheck(publicRoom, { if (!blocked && state.room == null) onPublicRoomChange(it) })
            Text("允许陌生人匹配（公开好友房）", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Start)
        }
        PillButton("创建房间", { controller.create(publicRoom) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Headphones,
            enabled = !blocked && state.room == null && state.selectedSong != null)
        PillButton(if (state.room == null) "匹配房间" else "重新匹配", controller::match, Modifier.fillMaxWidth(),
            icon = Icons.Rounded.Refresh, style = PillStyle.TONAL, enabled = !blocked && state.selectedSong != null)
        if (state.room != null) Text("重新匹配会先离开当前房间，再用上方选定的歌曲寻找新房间。", style = MaterialTheme.typography.bodySmall)
        ListenTogetherSectionTitle("加入朋友的房间")
        GlassTextField(invitation, {
            if (!blocked && state.room == null) {
                onInvitationChange(it)
                previewInput = ""
            }
        }, "粘贴一起听邀请链接")
        PillButton("预览邀请", {
            previewInput = invitation.trim()
            controller.preview(previewInput)
        }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Link, style = PillStyle.TONAL,
            enabled = !blocked && state.room == null && invitation.isNotBlank())
        val preview = state.preview?.takeIf { previewInput.isNotBlank() && previewInput == invitation.trim() && !state.busy && state.error == null }
        if (preview != null) {
            Column(Modifier.fillMaxWidth().clip(softCorner(14.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .05f)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("${preview.inviter.ifBlank { "好友" }}的一起听", fontWeight = FontWeight.SemiBold)
                Text(if (preview.active) "邀请有效${preview.onlineCount?.let { " · $it 人在线" }.orEmpty()}" else "邀请已失效", style = MaterialTheme.typography.bodySmall)
                if (preview.songTitle.isNotBlank()) Text(preview.songTitle, style = MaterialTheme.typography.bodySmall)
            }
        }
        PillButton("加入房间", { controller.join(invitation.trim()) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Headphones,
            enabled = !blocked && state.room == null && invitation.isNotBlank() && preview?.active != false)
        PillButton("恢复当前房间", controller::restore, Modifier.fillMaxWidth(), icon = Icons.Rounded.Refresh,
            style = PillStyle.OUTLINED, enabled = !blocked && state.room == null)
    }
}


@Composable
private fun ListenTogetherChatDialog(controller: ListenTogetherController, state: ListenTogetherState, draft: String, onDraftChange: (String) -> Unit) {
    val room = state.room
    val listState = rememberLazyListState()
    val messages = remember(state.messages) { state.messages.sortedBy { it.time }.asReversed() }
    val messageKeys = remember(messages) {
        val occurrences = mutableMapOf<String, Int>()
        messages.map { message ->
            val identity = "${message.id}:${message.uid}:${message.time}"
            val occurrence = occurrences[identity] ?: 0
            occurrences[identity] = occurrence + 1
            "message:$identity:$occurrence"
        }
    }
    val nearLatest by remember { derivedStateOf { listState.firstVisibleItemIndex < 2 } }
    LaunchedEffect(messages.firstOrNull()?.id) {
        if (nearLatest && messages.isNotEmpty()) listState.animateScrollToItem(0)
    }
    ListenTogetherDialog("房间聊天", { controller.showPanel(null) }, scrollable = false) {
        ListenTogetherStatus(state)
        if (room == null) {
            Text("加入房间后，与听友聊聊正在听的歌。")
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(room.onlineCount?.let { "$it 人一起听" } ?: "房间聊天", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                GlassTextButton(onClick = controller::refreshChat, enabled = !state.chatLoading && !state.busy) { Text("刷新") }
            }
            if (state.chatLoading) ListenTogetherLoading("正在读取聊天记录")
            if (room.chatRoomId.isNullOrBlank()) {
                Text("正在等待聊天室信息，可立即同步后重试。", style = MaterialTheme.typography.bodySmall)
                PillButton("立即同步", controller::sync, Modifier.fillMaxWidth(), style = PillStyle.TONAL, enabled = !state.busy)
            }
            LazyColumn(
                overscrollEffect = pageOverscroll(),
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = 96.dp),
                state = listState,
                reverseLayout = true,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                if (messages.isEmpty() && !state.chatLoading) item("empty") {
                    Text("还没有消息，聊聊正在听的歌吧。", Modifier.fillMaxWidth().padding(vertical = 20.dp),
                        style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                }
                itemsIndexed(messages, key = { index, _ -> messageKeys[index] }) { _, message -> ListenTogetherMessageRow(message) }
                if (state.chatMore) item("older") {
                    PillButton("加载更早消息", controller::loadMoreChat, Modifier.fillMaxWidth(), style = PillStyle.OUTLINED,
                        enabled = !state.chatLoading && !state.busy)
                }
            }
            GlassTextField(draft, { onDraftChange(it.take(100)) }, "聊聊这首歌", minLines = 2, maxLines = 3)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${draft.length}/100", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                GlassTextButton(onClick = { onDraftChange("") }, enabled = draft.isNotEmpty() && !state.busy) { Text("清空草稿") }
            }
            val sentCount = state.chatSent
            LaunchedEffect(sentCount) { if (sentCount > 0) onDraftChange("") }
            PillButton("发送", { controller.sendChat(draft.trim()) }, Modifier.fillMaxWidth(), icon = Icons.AutoMirrored.Rounded.Send,
                enabled = draft.isNotBlank() && !state.busy && !room.chatRoomId.isNullOrBlank())
            Text("发送后保留草稿，确认发出后可手动清空。", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun ListenTogetherMembersDialog(controller: ListenTogetherController, state: ListenTogetherState) {
    ListenTogetherDialog("房间成员", { controller.showPanel(null) }) {
        ListenTogetherStatus(state)
        val room = state.room
        if (room == null) {
            Text("当前没有加入房间。")
        } else {
            Text("${room.roomTypeLabel.ifBlank { "一起听房间" }} · ${room.onlineCount?.let { "$it 人在线" } ?: "正在获取人数"}")
            if (room.members.isEmpty()) Text("暂未获取到成员，试试立即同步。", style = MaterialTheme.typography.bodySmall)
            else LazyColumn(overscrollEffect = pageOverscroll(), modifier = Modifier.fillMaxWidth().heightIn(max = listenTogetherListHeight(340.dp))) {
                itemsIndexed(room.members, key = { index, member -> "member:$index:${member.uid}" }) { _, member ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ListenTogetherAvatar(member.avatar, member.nickname)
                        Text(member.nickname.ifBlank { "听友" }, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Start)
                    }
                }
            }
            PillButton("立即同步", controller::sync, Modifier.fillMaxWidth(), icon = Icons.Rounded.Sync, style = PillStyle.TONAL, enabled = !state.busy)
            PillButton("邀请朋友", { controller.showPanel("invite") }, Modifier.fillMaxWidth(), icon = Icons.Rounded.MailOutline, style = PillStyle.OUTLINED)
        }
    }
}

@Composable
private fun ListenTogetherInviteDialog(controller: ListenTogetherController, state: ListenTogetherState) {
    val context = LocalContext.current
    ListenTogetherDialog("私信邀请", { controller.showPanel(null) }) {
        ListenTogetherStatus(state)
        if (state.room == null) {
            Text("加入或创建房间后，可以邀请朋友一起听。")
        } else {
            Text("选择好友右侧的发送按钮，将房间邀请发给对方。", style = MaterialTheme.typography.bodySmall)
            if (state.friendsLoading) ListenTogetherLoading("正在加载好友")
            if (!state.friendsLoading && state.friends.isEmpty()) Text("暂无可邀请的好友，可刷新或复制邀请链接分享。")
            if (state.friends.isNotEmpty()) {
                LazyColumn(overscrollEffect = pageOverscroll(), modifier = Modifier.fillMaxWidth().heightIn(max = listenTogetherListHeight(360.dp))) {
                    itemsIndexed(state.friends, key = { index, friend -> "friend:$index:${friend.userId}" }) { _, friend ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ListenTogetherAvatar(friend.avatarUrl, friend.nickname, 34.dp)
                            Text(friend.nickname.ifBlank { "好友" }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Start)
                            PillButton("发送邀请", { controller.inviteFriend(friend.userId) }, style = PillStyle.TONAL,
                                enabled = !state.busy && !state.friendsLoading && !state.matching, height = 38.dp)
                        }
                    }
                }
            }
            PillButton("刷新好友", controller::loadFriends, Modifier.fillMaxWidth(), icon = Icons.Rounded.Refresh,
                style = PillStyle.OUTLINED, enabled = !state.friendsLoading && !state.busy)
            PillButton("复制邀请链接", { copyListenTogetherInvitation(context, controller) }, Modifier.fillMaxWidth(),
                icon = Icons.Rounded.ContentCopy, style = PillStyle.TONAL, enabled = !state.matching)
        }
    }
}

@Composable
private fun ListenTogetherMessageRow(message: MultiRoomMessage) {
    val colors = MaterialTheme.colorScheme
    val timeFormat = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        ListenTogetherAvatar(message.avatar, message.nickname, 30.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(message.nickname.ifBlank { "听友" }, style = MaterialTheme.typography.labelMedium, color = colors.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Start)
            if (message.time > 0L) Text(timeFormat.format(Date(message.time)), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            if (message.text.isNotBlank()) SelectionContainer {
                Text(message.text, Modifier.fillMaxWidth().clip(softCorner(14.dp)).background(colors.onSurface.copy(alpha = .06f)).padding(10.dp),
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurface, textAlign = TextAlign.Start)
            }
            if (!message.imageUrl.isNullOrBlank()) {
                UrlImage(message.imageUrl, Modifier.widthIn(max = 220.dp).fillMaxWidth().height(146.dp)
                    .clip(RoundedCornerShape(14.dp)).background(colors.onSurface.copy(alpha = .06f))
                    .semantics { contentDescription = "${message.nickname.ifBlank { "听友" }}发送的图片" }) {
                    Text("图片加载中或暂不可用", Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun ListenTogetherSongRow(song: NeteaseSong, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(softCorner(14.dp))
            .background(if (selected) controlAccent().copy(alpha = .10f) else colors.onSurface.copy(alpha = .035f))
            .clickable(enabled = enabled, onClick = onClick).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        UrlImage(song.coverUrl, Modifier.size(42.dp).clip(RoundedCornerShape(8.dp)).background(colors.onSurface.copy(alpha = .06f))) {
            StyledIcon(Icons.Rounded.MusicNote, null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(song.title.ifBlank { "未知歌曲" }, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Start)
            Text(song.artists.joinToString(" / ").ifBlank { "未知艺术家" }, style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Start)
            if (song.unavailable) Text("暂不可用", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
        if (selected) StyledIcon(Icons.Rounded.Check, "已选为匹配歌曲", Modifier.size(20.dp), tint = controlAccent())
    }
}

@Composable
private fun ListenTogetherAvatar(url: String?, nickname: String, size: Dp = 38.dp) {
    val colors = MaterialTheme.colorScheme
    UrlImage(url?.takeIf { it.isNotBlank() }, Modifier.size(size).clip(CircleShape).background(colors.primary.copy(alpha = .12f))
        .semantics { contentDescription = "${nickname.ifBlank { "听友" }}的头像" }) {
        Text(nickname.trim().take(1).ifBlank { "听" }, style = MaterialTheme.typography.labelMedium, color = colors.primary)
    }
}

@Composable
private fun ListenTogetherDialog(title: String, onDismiss: () -> Unit, scrollable: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    GlassDialog(
        onDismissRequest = onDismiss,
        title = title,
        confirmButton = {
            val dismiss = LocalGlassDialogDismiss.current ?: onDismiss
            GlassTextButton(onClick = dismiss) { Text("关闭") }
        },
        text = { if (scrollable) ListenTogetherScrollBody(content) else ListenTogetherFixedBody(content) },
    )
}

@Composable
private fun ListenTogetherFixedBody(content: @Composable ColumnScope.() -> Unit) {
    val maxHeight = (LocalConfiguration.current.screenHeightDp.dp * .62f).coerceIn(160.dp, 620.dp)
    Column(Modifier.fillMaxWidth().heightIn(max = maxHeight),
        verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.Start, content = content)
}

@Composable
private fun ListenTogetherScrollBody(content: @Composable ColumnScope.() -> Unit) {
    val maxHeight = (LocalConfiguration.current.screenHeightDp.dp * .56f).coerceIn(120.dp, 560.dp)
    Column(Modifier.fillMaxWidth().heightIn(max = maxHeight).pageVerticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.Start, content = content)
}

@Composable
private fun listenTogetherListHeight(maximum: Dp): Dp = (LocalConfiguration.current.screenHeightDp.dp * .30f).coerceIn(80.dp, maximum)

@Composable
private fun ListenTogetherSectionTitle(title: String) {
    if (vendorSettings()) return Overline(title, Modifier.padding(top = 8.dp))
    Text(title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Start)
}

@Composable
private fun ListenTogetherStatus(state: ListenTogetherState) {
    if (state.busy) ListenTogetherLoading(state.status.ifBlank { "正在处理…" })
    else if (state.status.isNotBlank()) Text(state.status, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Start)
    state.error?.takeIf { it.isNotBlank() }?.let { error ->
        Text(listenTogetherErrorText(error), Modifier.fillMaxWidth().clip(softCorner(12.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .06f)).padding(10.dp),
            color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Start)
    }
}

@Composable
private fun ListenTogetherLoading(label: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        OlbyineSpinner(Modifier.size(18.dp), strokeWidth = 2.dp)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Start)
    }
}

private fun copyListenTogetherInvitation(context: Context, controller: ListenTogetherController) {
    val link = controller.invitation()
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    if (!link.isNullOrBlank() && clipboard != null) {
        clipboard.setPrimaryClip(ClipData.newPlainText("一起听邀请", link))
        notice(context, "已复制一起听邀请")
    } else {
        notice(context, "暂时无法获取邀请，请稍后重试")
    }
}

internal fun listenTogetherErrorText(error: String): String {
    val text = error.trim()
    val diagnostic = text.startsWith("{") || text.startsWith("[") || text.contains('\n') || text.contains('\r') ||
        Regex("https?://|exception|stacktrace|failedcode|cookie|token|authorization|response|request|[a-z]+[=:]", RegexOption.IGNORE_CASE).containsMatchIn(text)
    return if (text.isBlank() || text.length > 180 || diagnostic || text.none { it in '\u4e00'..'\u9fff' }) {
        "操作暂未完成，请稍后重试。"
    } else text
}
