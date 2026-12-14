@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.olbyine.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.HapticArea
import com.olbyine.music.data.NeteaseClient
import com.olbyine.music.data.NeteasePlaylistSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal enum class NeteasePlaylistSort { DEFAULT, MOST_USED }

@Composable
internal fun PickerChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .clip(shape)
            .background(
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun NeteasePlaylistPicker(
    client: NeteaseClient,
    libraryPlaylists: List<com.olbyine.music.data.Playlist>,
    libraryTracks: List<com.olbyine.music.data.Track> = emptyList(),
    onPick: (NeteasePlaylistSummary) -> Unit,
    onPickLibrary: (String) -> Unit,
    onCreateLibrary: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val (state, retry) = rememberLoad(client.signedIn) {
        if (!client.signedIn) error("登录网易云音乐后才能收藏到歌单")
        client.playlists().filter { it.own && !it.liked }
    }
    var naming by remember { mutableStateOf(false) }
    var namingLibrary by remember { mutableStateOf(false) }
    var libraryMode by remember { mutableStateOf(false) }
    val libraryTrackById = remember(libraryTracks) { libraryTracks.associateBy(com.olbyine.music.data.Track::id) }
    val pickerContext = LocalContext.current
    var sortMode by remember { mutableStateOf(NeteasePlaylistSortStore.sortMode(pickerContext)) }
    val usage = remember(state.value) { NeteasePlaylistSortStore.usage(pickerContext) }
    val sorted = remember(state.value, sortMode, usage) {
        val lists = state.value.orEmpty()
        when (sortMode) {
            NeteasePlaylistSort.DEFAULT -> lists
            NeteasePlaylistSort.MOST_USED -> lists.sortedWith(
                compareByDescending<NeteasePlaylistSummary> { usage[it.id] ?: 0L }
                    .thenByDescending { it.playCount },
            )
        }
    }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val pickState = androidx.compose.foundation.lazy.rememberLazyListState()
    val pickAtTop by remember(pickState) {
        androidx.compose.runtime.derivedStateOf { pickState.firstVisibleItemIndex == 0 && pickState.firstVisibleItemScrollOffset <= 2 }
    }
    GlassBottomSheet(onDismissRequest = onDismiss, dismissBlocked = !pickAtTop, protectContentScroll = true) {
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
            Text(
                "收藏到歌单",
                Modifier.padding(horizontal = 22.dp),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.size(10.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 22.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PickerChip("默认顺序", !libraryMode && sortMode == NeteasePlaylistSort.DEFAULT) {
                    libraryMode = false
                    sortMode = NeteasePlaylistSort.DEFAULT
                    NeteasePlaylistSortStore.setSortMode(pickerContext, sortMode)
                }
                PickerChip("常用优先", !libraryMode && sortMode == NeteasePlaylistSort.MOST_USED) {
                    libraryMode = false
                    sortMode = NeteasePlaylistSort.MOST_USED
                    NeteasePlaylistSortStore.setSortMode(pickerContext, sortMode)
                }
                PickerChip("音乐库歌单", libraryMode) {
                    libraryMode = true
                }
            }
            Spacer(Modifier.size(8.dp))
            if (libraryMode) {
                LazyColumn(Modifier.fillMaxWidth(), state = pickState) {
                    item(key = "library-new") {
                        PickerRow(
                            leading = {
                                Box(
                                    Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .08f)),
                                    contentAlignment = Alignment.Center,
                                ) { StyledIcon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.onSurface) }
                            },
                            title = "新建歌单",
                            subtitle = "在音乐库里新建，并把这首歌放进去",
                            onClick = { namingLibrary = true },
                        )
                    }
                    items(libraryPlaylists, key = { it.id }) { playlist ->
                        PickerRow(
                            leading = {
                                CoverMosaic(
                                    remember(playlist.trackIds, libraryTrackById) {
                                        playlist.trackIds.asSequence().mapNotNull(libraryTrackById::get).take(4).toList()
                                    },
                                    Modifier.size(48.dp),
                                    12.dp,
                                    playlist.id,
                                )
                            },
                            title = playlist.name,
                            subtitle = "${playlist.trackIds.size} 首",
                            onClick = {
                                haptics.click(HapticArea.MENUS)
                                onPickLibrary(playlist.id)
                            },
                        )
                    }
                }
            } else {
                val lists = if (state.value == null) null else sorted
                if (lists == null) {
                    LoadingOrError(state.loading, state.error, retry)
                } else {
                    LazyColumn(Modifier.fillMaxWidth(), state = pickState) {
                        item(key = "new") {
                            PickerRow(
                                leading = {
                                    Box(
                                        Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .08f)),
                                        contentAlignment = Alignment.Center,
                                    ) { StyledIcon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.onSurface) }
                                },
                                title = "新建歌单",
                                subtitle = null,
                                onClick = { naming = true },
                            )
                        }
                        items(lists, key = { it.id }) { playlist ->
                            PickerRow(
                                leading = {
                                    UrlImage(playlist.coverUrl?.let { "$it?param=120y120" }, Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))) {
                                        Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .08f)), contentAlignment = Alignment.Center) {
                                            StyledIcon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                },
                                title = playlist.name,
                                subtitle = "${playlist.trackCount} 首",
                                onClick = {
                                    haptics.click(HapticArea.MENUS)
                                    NeteasePlaylistSortStore.touch(pickerContext, playlist.id)
                                    onPick(playlist)
                                },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.size(12.dp))
        }
    }
    if (namingLibrary) {
        PlaylistNameDialog("新建音乐库歌单", "", { namingLibrary = false }) { name ->
            namingLibrary = false
            onCreateLibrary(name)
        }
    }
    if (naming) {
        PlaylistNameDialog("新建网易云歌单", "", { naming = false }) { name ->
            naming = false
            scope.launch {
                try {
                    val id = client.createPlaylist(name)
                    NeteasePlaylistSortStore.touch(pickerContext, id)
                    onPick(NeteasePlaylistSummary(id, name, null, 0, "", liked = false, own = true))
                } catch (error: Throwable) {
                    if (error is CancellationException) throw error
                    retry()
                }
            }
        }
    }
}

@Composable
internal fun PickerRow(leading: @Composable () -> Unit, title: String, subtitle: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        leading()
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun ScPlaylistPicker(
    client: com.olbyine.music.data.SoundCloudClient,
    trackId: Long,
    libraryPlaylists: List<com.olbyine.music.data.Playlist>,
    libraryTracks: List<com.olbyine.music.data.Track> = emptyList(),
    onDone: (String) -> Unit,
    onPickLibrary: (String) -> Unit,
    onCreateLibrary: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val (state, retry) = rememberLoad(trackId) {
        if (!client.signedIn) error("登录 SoundCloud 后才能加入歌单")
        client.ownPlaylists()
    }
    var naming by remember { mutableStateOf(false) }
    var namingLibrary by remember { mutableStateOf(false) }
    var libraryMode by remember { mutableStateOf(false) }
    val libraryTrackById = remember(libraryTracks) { libraryTracks.associateBy(com.olbyine.music.data.Track::id) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val run: (suspend () -> Unit, String) -> Unit = { action, done ->
        busy = true
        scope.launch {
            try {
                action()
                haptics.confirm(HapticArea.MENUS)
                onDone(done)
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                onDone(error.message ?: "操作失败")
            }
            busy = false
        }
    }
    val pickState = androidx.compose.foundation.lazy.rememberLazyListState()
    val pickAtTop by remember(pickState) {
        androidx.compose.runtime.derivedStateOf { pickState.firstVisibleItemIndex == 0 && pickState.firstVisibleItemScrollOffset <= 2 }
    }
    GlassBottomSheet(onDismissRequest = onDismiss, dismissBlocked = !pickAtTop, protectContentScroll = true) {
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
            Text("加入 SoundCloud 歌单", Modifier.padding(horizontal = 22.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.size(10.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 22.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PickerChip("SoundCloud 歌单", !libraryMode) { libraryMode = false }
                PickerChip("音乐库歌单", libraryMode) { libraryMode = true }
            }
            Spacer(Modifier.size(8.dp))
            if (libraryMode) {
                LazyColumn(Modifier.fillMaxWidth(), state = pickState) {
                    item(key = "library-new") {
                        PickerRow(
                            leading = {
                                Box(
                                    Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .08f)),
                                    contentAlignment = Alignment.Center,
                                ) { StyledIcon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.onSurface) }
                            },
                            title = "新建歌单",
                            subtitle = "在音乐库里新建，并把这首歌放进去",
                            onClick = { if (!busy) namingLibrary = true },
                        )
                    }
                    items(libraryPlaylists, key = { it.id }) { playlist ->
                        PickerRow(
                            leading = {
                                CoverMosaic(
                                    remember(playlist.trackIds, libraryTrackById) {
                                        playlist.trackIds.asSequence().mapNotNull(libraryTrackById::get).take(4).toList()
                                    },
                                    Modifier.size(48.dp),
                                    12.dp,
                                    playlist.id,
                                )
                            },
                            title = playlist.name,
                            subtitle = "${playlist.trackIds.size} 首",
                            onClick = {
                                if (!busy) {
                                    haptics.click(HapticArea.MENUS)
                                    onPickLibrary(playlist.id)
                                }
                            },
                        )
                    }
                }
            } else {
                val lists = state.value
                if (lists == null) {
                    LoadingOrError(state.loading, state.error, retry)
                } else {
                LazyColumn(Modifier.fillMaxWidth(), state = pickState) {
                    item(key = "new") {
                        PickerRow(
                            leading = {
                                Box(
                                    Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .08f)),
                                    contentAlignment = Alignment.Center,
                                ) { StyledIcon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.onSurface) }
                            },
                            title = "新建歌单",
                            subtitle = null,
                            onClick = { if (!busy) naming = true },
                        )
                    }
                    items(lists, key = { it.urn }) { playlist ->
                        PickerRow(
                            leading = {
                                UrlImage(playlist.artworkUrl, Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))) {
                                    Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .08f)), contentAlignment = Alignment.Center) {
                                        StyledIcon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            },
                            title = playlist.title,
                            subtitle = "${playlist.trackCount} 首",
                            onClick = {
                                if (!busy) {
                                    haptics.click(HapticArea.MENUS)
                                    run({ client.addToPlaylist(playlist.id, trackId) }, "已加入「${playlist.title}」")
                                }
                            },
                        )
                    }
                }
            }
            }
            Spacer(Modifier.size(12.dp))
        }
    }
    if (namingLibrary) {
        PlaylistNameDialog("新建音乐库歌单", "", { namingLibrary = false }) { name ->
            namingLibrary = false
            onCreateLibrary(name)
        }
    }
    if (naming) {
        PlaylistNameDialog("新建 SoundCloud 歌单", "", { naming = false }) { name ->
            naming = false
            run({ client.createPlaylist(name, trackId) }, "已新建歌单「$name」")
        }
    }
}

internal object NeteasePlaylistSortStore {
    private const val FILE = "olbyine_ncm_picker"
    private const val KEY_SORT = "sort_mode"

    private fun prefs(context: android.content.Context) =
        context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE)

    fun sortMode(context: android.content.Context): NeteasePlaylistSort =
        if (prefs(context).getString(KEY_SORT, "") == "MOST_USED") NeteasePlaylistSort.MOST_USED else NeteasePlaylistSort.DEFAULT

    fun setSortMode(context: android.content.Context, mode: NeteasePlaylistSort) {
        prefs(context).edit().putString(KEY_SORT, if (mode == NeteasePlaylistSort.MOST_USED) "MOST_USED" else "DEFAULT").apply()
    }

    fun touch(context: android.content.Context, id: Long) {
        prefs(context).edit().putLong("used_$id", System.currentTimeMillis()).apply()
    }

    fun usage(context: android.content.Context): Map<Long, Long> {
        val stored = prefs(context).all
        val result = HashMap<Long, Long>(stored.size)
        stored.forEach { (key, value) ->
            if (key.startsWith("used_") && value is Long) {
                key.removePrefix("used_").toLongOrNull()?.let { result[it] = value }
            }
        }
        return result
    }
}
