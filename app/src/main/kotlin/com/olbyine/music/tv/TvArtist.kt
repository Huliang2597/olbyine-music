package com.olbyine.music.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olbyine.music.data.NeteaseArtistHome
import com.olbyine.music.data.NeteasePlaylistSummary
import com.olbyine.music.data.NeteaseSong
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 网易云艺人主页：大背景图、头像、身份和简介，播放热门歌曲；
 * 下面是热门歌曲和专辑两排卡片，简介可以展开看全文。
 */
@Composable
internal fun TvArtistPage(
    store: TvStore,
    id: Long,
    name: String,
    actions: TvActions,
    memory: TvFocusMemory,
    onOpen: (TvCollection) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var home by remember(id) { mutableStateOf<NeteaseArtistHome?>(null) }
    var songs by remember(id) { mutableStateOf<List<NeteaseSong>?>(null) }
    var albums by remember(id) { mutableStateOf<List<NeteasePlaylistSummary>>(emptyList()) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    var aboutOpen by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) {
        coroutineScope {
            launch { runCatching { store.artistHome(id) }.onSuccess { home = it }.onFailure { error = it.message ?: "加载失败" } }
            launch { songs = runCatching { store.artistTopSongs(id) }.getOrDefault(emptyList()) }
            launch { albums = runCatching { store.artistAlbums(id) }.getOrDefault(emptyList()) }
        }
    }

    val play = remember { FocusRequester() }
    val about = remember { FocusRequester() }
    var anyFocused by remember { mutableStateOf(false) }
    if (memory.restore == null) TvInitialFocus(play) { anyFocused }
    LaunchedEffect(memory.restore) {
        if (memory.restore != null) {
            delay(700)
            memory.restore = null
        }
    }
    LaunchedEffect(aboutOpen) { if (aboutOpen) { delay(80); runCatching { about.requestFocus() } } }

    val artist = home
    val backdrop = rememberTvBitmap(artist?.coverUrl ?: artist?.avatarUrl, 960)
    val backdropImage = remember(backdrop) { backdrop?.asImageBitmap() }
    val top = songs.orEmpty()
    val shelves = remember(top, albums) {
        listOf(
            TvShelfData("top", "热门歌曲", actions.songCards("artist-$id", top.take(30))),
            TvShelfData("albums", "专辑", albums.map { actions.neteaseCard(it, onOpen) }),
        )
    }

    Box(Modifier.fillMaxSize().background(TvColors.Background).onFocusChanged { anyFocused = it.hasFocus }) {
        // 背景图只画一次，不做动画
        if (backdropImage != null) {
            Image(backdropImage, null, Modifier.fillMaxWidth().height(460.dp), contentScale = ContentScale.Crop, alpha = .55f)
        }
        Box(
            Modifier.fillMaxWidth().height(462.dp)
                .background(Brush.verticalGradient(listOf(Color(0x66000000), Color(0x330F1014), TvColors.Background))),
        )
        // 左边压暗，名字和简介在亮色背景图上也看得清
        Box(
            Modifier.fillMaxWidth().height(462.dp)
                .background(Brush.horizontalGradient(0f to Color(0xCC0F1014), .55f to Color(0x660F1014), 1f to Color.Transparent)),
        )
        LazyColumn(
            Modifier.fillMaxSize(),
            state = rememberLazyListState(),
            contentPadding = PaddingValues(bottom = 64.dp),
            verticalArrangement = Arrangement.spacedBy(30.dp),
        ) {
            item(key = "head") {
                Column(Modifier.fillMaxWidth().padding(start = TvSafeH, end = TvSafeH, top = 120.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TvCover(TvArt.Url(artist?.avatarUrl), Modifier.size(132.dp), 66.dp, 320)
                        Spacer(Modifier.width(28.dp))
                        Column(Modifier.weight(1f)) {
                            Text(artist?.name ?: name, color = TvColors.TextPrimary, fontSize = 44.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val tags = listOfNotNull(
                                artist?.alias?.takeIf { it.isNotBlank() },
                                artist?.identity?.takeIf { it.isNotBlank() },
                            ).joinToString("  ·  ")
                            if (tags.isNotBlank()) TvLine(tags, TvColors.TextSecondary, 18.sp)
                            val counts = listOfNotNull(
                                artist?.songCount?.takeIf { it > 0 }?.let { "$it 首歌曲" },
                                artist?.albumCount?.takeIf { it > 0 }?.let { "$it 张专辑" },
                                artist?.mvCount?.takeIf { it > 0 }?.let { "$it 个 MV" },
                            ).joinToString("  ·  ")
                            if (counts.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(counts, color = TvColors.TextMuted, fontSize = 16.sp)
                            }
                        }
                    }
                    artist?.briefDesc?.takeIf { it.isNotBlank() }?.let { desc ->
                        Spacer(Modifier.height(18.dp))
                        Text(desc, color = TvColors.TextSecondary, fontSize = 17.sp, lineHeight = 26.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 860.dp))
                    }
                    Spacer(Modifier.height(22.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        TvPill("播放热门歌曲", icon = Icons.Rounded.PlayArrow, requester = play) {
                            val index = top.indexOfFirst { !it.unavailable }
                            if (index >= 0) actions.playNetease(top, index)
                        }
                        TvPill("随机播放", icon = Icons.Rounded.Shuffle) { if (top.isNotEmpty()) actions.playNetease(top, 0, shuffle = true) }
                        if (artist != null && (artist.briefDesc.isNotBlank() || artist.sections.isNotEmpty())) {
                            TvPill(if (aboutOpen) "收起简介" else "艺人简介", icon = Icons.Rounded.Info) { aboutOpen = !aboutOpen }
                        }
                    }
                    when {
                        error != null && artist == null -> { Spacer(Modifier.height(16.dp)); Text("加载失败：$error", color = TvColors.TextSecondary, fontSize = 17.sp) }
                        songs == null -> { Spacer(Modifier.height(16.dp)); Text("正在加载…", color = TvColors.TextSecondary, fontSize = 17.sp) }
                    }
                }
            }
            if (aboutOpen && artist != null) {
                // 简介按段落拆开，每段单独可选中，长简介也能一段段往下看
                val paragraphs = buildList {
                    if (artist.briefDesc.isNotBlank()) add("" to artist.briefDesc)
                    addAll(artist.sections)
                }
                itemsIndexed(paragraphs, key = { i, _ -> "about:$i" }) { index, (title, text) ->
                    TvFocusable(
                        Modifier.padding(horizontal = TvSafeH).widthIn(max = 960.dp).fillMaxWidth(),
                        RoundedCornerShape(16.dp), 1.01f,
                        idleColor = Color(0x14FFFFFF), focusedColor = Color(0x2EFFFFFF),
                        requester = if (index == 0) about else null,
                        label = listOf(title, text).filter { it.isNotBlank() }.joinToString("，"),
                        onClick = {},
                    ) {
                        Column(Modifier.padding(horizontal = 26.dp, vertical = 20.dp)) {
                            if (title.isNotBlank()) {
                                Text(title, color = TvColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(8.dp))
                            }
                            Text(text, color = TvColors.TextSecondary, fontSize = 17.sp, lineHeight = 28.sp)
                        }
                    }
                }
            }
            tvShelves(shelves, memory, play, entryTaken = true)
        }
    }
}
