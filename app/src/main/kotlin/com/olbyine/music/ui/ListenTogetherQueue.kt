package com.olbyine.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.ListenTogetherController
import com.olbyine.music.data.ListenTogetherProtocol
import com.olbyine.music.data.ListenTogetherState
import com.olbyine.music.data.MultiRoomQueueEntry
import com.olbyine.music.data.MultiRoomSong
import com.olbyine.music.data.Track
import kotlinx.coroutines.delay

@Composable
internal fun ListenTogetherQueueContent(controller: ListenTogetherController, state: ListenTogetherState, currentTrack: Track?) {
    val room = state.room ?: return
    var history by rememberSaveable(room.roomId) { mutableStateOf(false) }
    var removing by remember(room.roomId) { mutableStateOf<MultiRoomQueueEntry?>(null) }
    val waiting = ListenTogetherProtocol.waitingQueue(state.queueEntries, room.playback?.song?.songBizId)
    val entries = if (history) state.queueHistory else waiting
    val loading = if (history) state.queueHistoryLoading else state.queueLoading
    val more = if (history) state.queueHistoryMore else state.queueMore
    val ready = !state.busy && !state.matching
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(room.roomId, history) {
        while (true) {
            controller.refreshQueue(history)
            delay(5000)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassTextButton(onClick = { history = false }) { Text("正在听", fontWeight = if (!history) FontWeight.Bold else FontWeight.Normal, color = if (!history) colors.primary else colors.onSurfaceVariant) }
            GlassTextButton(onClick = { history = true }) { Text("听过的", fontWeight = if (history) FontWeight.Bold else FontWeight.Normal, color = if (history) colors.primary else colors.onSurfaceVariant) }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!history) {
                item("now-header") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("大家正在听", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        PillButton("推荐歌曲", { controller.showPanel("recommend") }, style = PillStyle.TONAL, enabled = ready, height = 36.dp)
                    }
                }
                item("now-song") {
                    val current = room.playback?.song
                    val known = (state.queueEntries + state.queueHistory).firstOrNull { it.song.songBizId == current?.songBizId }
                    if (current != null) {
                        val track = (currentTrack ?: state.currentRoomTrack)?.takeIf { it.id == "ncm:${current.songId}" }
                        val entry = known ?: MultiRoomQueueEntry(current, track?.title ?: "正在读取房间歌曲…", track?.artist.orEmpty(), track?.artworkUrl.orEmpty(), "", false, false, null)
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.onSurface.copy(alpha = .045f)).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ListenTogetherQueueSong(entry, recommenderName(current, known?.recommender.orEmpty(), state), Modifier.weight(1f))
                            GhostIconButton(Icons.Rounded.ThumbUp, "赞当前歌曲，${room.playback.likeCount}", controller::like, size = 42.dp, iconSize = 21.dp, enabled = ready)
                        }
                    } else Text("房间暂时没有正在播放的歌曲", style = MaterialTheme.typography.bodySmall)
                }
                item("waiting-header") {
                    Text("即将播放 · ${maxOf(room.playback?.waitSongCount ?: 0, waiting.size)}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                }
            }
            if (state.error != null) item("error") {
                Text("${listenTogetherErrorText(state.error)} 可刷新重试。", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            itemsIndexed(entries, key = { _, entry -> "entry:${entry.song.songBizId}" }) { index, entry ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${index + 1}", Modifier.size(22.dp), style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), color = colors.onSurfaceVariant)
                    ListenTogetherQueueSong(entry, recommenderName(entry.song, entry.recommender, state), Modifier.weight(1f))
                    if (!history && entry.selfRecommended) GhostIconButton(Icons.Rounded.DeleteOutline, "删除推荐 ${entry.title}", { removing = entry }, size = 36.dp, iconSize = 19.dp, enabled = ready)
                    if (!history) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        GhostIconButton(Icons.Rounded.VerticalAlignTop, "顶歌 ${entry.title}", { controller.upRecommendation(entry) }, size = 42.dp, iconSize = 21.dp, enabled = ready && !entry.uped)
                        entry.upCount?.let { Text(if (entry.uped) "已顶 $it" else "$it", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant) }
                    }
                }
            }
            if (loading) item("loading") {
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("正在读取${if (history) "听歌记录" else "待播列表"}…", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (!loading && entries.isEmpty()) item("empty") { Text(if (history) "还没有听歌记录" else "还没有待播歌曲，推荐一首给大家吧。", Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
            item("refresh") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassTextButton(onClick = { controller.refreshQueue(history) }, enabled = !loading) { Text("刷新") }
                    if (more) GlassTextButton(onClick = { controller.refreshQueue(history, true) }, enabled = !loading) { Text("加载更多") }
                }
            }
        }
    }
    val target = removing
    if (target != null) GlassDialog(
        onDismissRequest = { removing = null }, title = "删除这首推荐？",
        text = { Text(target.title) },
        confirmButton = { GlassTextButton(onClick = { removing = null; controller.removeRecommendation(target) }, enabled = ready) { Text("删除推荐") } },
        dismissButton = { val dismiss = LocalGlassDialogDismiss.current ?: { removing = null }; GlassTextButton(onClick = dismiss) { Text("取消") } },
    )
}

@Composable
private fun ListenTogetherQueueSong(entry: MultiRoomQueueEntry, recommender: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        UrlImage(entry.cover.takeIf { it.isNotBlank() }, Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(colors.onSurface.copy(alpha = .06f))) {
            StyledIcon(Icons.Rounded.MusicNote, null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(entry.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (entry.artist.isNotBlank()) Text(entry.artist, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (entry.song.songRcmdUid == "0") "系统推荐" else "$recommender 推荐", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun recommenderName(song: MultiRoomSong, nickname: String, state: ListenTogetherState): String =
    if (song.songRcmdUid == "0") "系统推荐" else nickname.ifBlank { state.room?.members?.firstOrNull { it.uid == song.songRcmdUid }?.nickname ?: "听友" }
