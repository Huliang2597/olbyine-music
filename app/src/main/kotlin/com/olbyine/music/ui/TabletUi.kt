package com.olbyine.music.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import top.yukonga.miuix.kmp.basic.NavigationRail
import top.yukonga.miuix.kmp.basic.NavigationRailItem
import top.yukonga.miuix.kmp.basic.SmallTitle
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olbyine.music.AppDestination
import com.olbyine.music.data.HapticArea
import com.olbyine.music.data.Playlist

internal data class AppLayout(val tablet: Boolean, val sidebarWidth: Dp, val compactRail: Boolean, val splitPlayer: Boolean) {
    companion object {
        val Phone = AppLayout(tablet = false, sidebarWidth = 0.dp, compactRail = false, splitPlayer = false)

        fun of(mode: String, widthDp: Int, heightDp: Int, smallestWidthDp: Int = minOf(widthDp, heightDp)): AppLayout {
            val tablet = when (mode) {
                "tablet" -> true
                "phone" -> false
                else -> widthDp >= 600
            }
            if (!tablet) return Phone
            val compact = widthDp < 600
            val phoneDevice = smallestWidthDp < 600
            return AppLayout(
                tablet = true,
                sidebarWidth = when {
                    compact -> 76.dp
                    widthDp >= 1000 -> 272.dp
                    else -> 232.dp
                },
                compactRail = compact,
                splitPlayer = widthDp >= 600 && widthDp > heightDp && !(mode == "auto" && phoneDevice),
            )
        }
    }
}

internal val LocalAppLayout = compositionLocalOf { AppLayout.Phone }

private data class SidebarEntry(val key: String, val label: String, val icon: ImageVector)

@Composable
internal fun TabletSidebar(
    layout: AppLayout,
    destination: AppDestination,
    section: LibrarySection,
    playlists: List<Playlist>,
    activePlaylistId: String?,
    favoriteCount: Int,
    source: BackdropSource,
    onLibrary: (LibrarySection) -> Unit,
    onPlaylist: (String) -> Unit,
    onDestination: (AppDestination) -> Unit,
    onWebDav: () -> Unit,
    modifier: Modifier = Modifier,
    streamingProvider: String = "netease",
    onStreaming: (String) -> Unit = { onDestination(AppDestination.ONLINE) },
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    val haptics = rememberHaptics()
    val material = LocalStyleSpec.current.style == com.olbyine.music.data.UiStyle.MATERIAL
    val style = GlassStyle(
        cornerRadius = 0.dp,
        blur = if (material) 0.dp else 30.dp,
        tint = if (material) colors.surfaceContainerLow else colors.surfaceContainer.copy(alpha = if (dark) .58f else .62f),
        saturation = 1.8f,
        fallback = colors.surfaceContainer,
    )
    val divider = colors.outlineVariant.copy(alpha = .5f)
    val liquid = LocalGlasmio.current
    val library = listOf(
        SidebarEntry(LibrarySection.ALL.name, "全部歌曲", Icons.Rounded.MusicNote),
        SidebarEntry(LibrarySection.FAVORITES.name, if (favoriteCount > 0 && !layout.compactRail) "收藏 · $favoriteCount" else "收藏", Icons.Rounded.Favorite),
        SidebarEntry(LibrarySection.ALBUMS.name, "专辑", Icons.Rounded.Album),
        SidebarEntry(LibrarySection.COMPOSERS.name, "作曲人", Icons.Rounded.EditNote),
        SidebarEntry(LibrarySection.FOLDERS.name, "文件夹", Icons.Rounded.FolderOpen),
        SidebarEntry(LibrarySection.PLAYLISTS.name, "歌单", Icons.AutoMirrored.Rounded.QueueMusic),
    )
    val inLibrary = destination == AppDestination.LIBRARY || destination == AppDestination.NOW_PLAYING
    fun selectedLibrary(key: String) = inLibrary && section.name == key && (key != LibrarySection.PLAYLISTS.name || activePlaylistId == null)
    val click: (() -> Unit) -> () -> Unit = { action -> { haptics.tick(HapticArea.GESTURES); action() } }

    SidebarSurface(
        modifier
            .fillMaxHeight()
            .then(
                // 液态玻璃：侧栏悬浮在页面上，四周留出一圈
                if (liquid) {
                    Modifier.statusBarsPadding().navigationBarsPadding().padding(start = 8.dp, top = 4.dp, bottom = 8.dp)
                        .glass(source, style.copy(cornerRadius = 28.dp, lens = true, shadow = 12.dp))
                } else {
                    (if (miuixStyle() || couiStyle()) Modifier.background(colors.surfaceContainerLow) else Modifier.glass(source, style))
                        .drawBehind { drawLine(divider, Offset(size.width - 1f, 0f), Offset(size.width - 1f, size.height), 1f) }
                        .statusBarsPadding()
                        .navigationBarsPadding()
                },
            ),
    ) {
        if (layout.compactRail) {
            SidebarScroll(layout, Modifier.fillMaxWidth().weight(1f)) {
                library.forEach { entry ->
                    RailItem(entry.icon, entry.label, selectedLibrary(entry.key), click { onLibrary(LibrarySection.valueOf(entry.key)) })
                }
                Spacer(Modifier.height(6.dp))
                RailItem(Icons.Rounded.Cloud, "网易云", destination == AppDestination.ONLINE && streamingProvider == "netease", click { onStreaming("netease") })
                RailItem(Icons.Rounded.QueueMusic, "洛雪", destination == AppDestination.ONLINE && streamingProvider == "kuwo", click { onStreaming("kuwo") })
                RailItem(Icons.Rounded.Waves, "SoundCloud", destination == AppDestination.ONLINE && streamingProvider == "soundcloud", click { onStreaming("soundcloud") })
                RailItem(Icons.Rounded.Storage, "Navidrome", destination == AppDestination.ONLINE && streamingProvider == "navidrome", click { onStreaming("navidrome") })
                RailItem(Icons.Rounded.Dns, "WebDAV", false, click(onWebDav))
            }
            RailItem(Icons.Rounded.Settings, "设置", destination == AppDestination.SETTINGS, click { onDestination(AppDestination.SETTINGS) },
                Modifier.align(Alignment.CenterHorizontally).padding(bottom = 10.dp))
        } else {
            SidebarScroll(layout, Modifier.fillMaxWidth().weight(1f)) {
                Text(
                    "Olbyine",
                    Modifier.padding(start = if (miuixStyle()) 24.dp else 10.dp, top = 18.dp, bottom = 10.dp),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                SidebarLabel("资料库")
                library.forEach { entry ->
                    SidebarItem(entry.icon, entry.label, selectedLibrary(entry.key), click { onLibrary(LibrarySection.valueOf(entry.key)) })
                }
                SidebarLabel("在线")
                SidebarItem(Icons.Rounded.Cloud, "网易云音乐", destination == AppDestination.ONLINE && streamingProvider == "netease", click { onStreaming("netease") })
                SidebarItem(Icons.AutoMirrored.Rounded.QueueMusic, "洛雪音乐", destination == AppDestination.ONLINE && streamingProvider == "kuwo", click { onStreaming("kuwo") })
                SidebarItem(Icons.Rounded.Waves, "SoundCloud", destination == AppDestination.ONLINE && streamingProvider == "soundcloud", click { onStreaming("soundcloud") })
                SidebarItem(Icons.Rounded.Storage, "Navidrome", destination == AppDestination.ONLINE && streamingProvider == "navidrome", click { onStreaming("navidrome") })
                SidebarItem(Icons.Rounded.Dns, "WebDAV 与 NAS", false, click(onWebDav))
                if (playlists.isNotEmpty()) {
                    SidebarLabel("我的歌单")
                    playlists.forEach { playlist ->
                        SidebarItem(
                            Icons.AutoMirrored.Rounded.QueueMusic,
                            playlist.name,
                            inLibrary && section == LibrarySection.PLAYLISTS && activePlaylistId == playlist.id,
                            click { onPlaylist(playlist.id) },
                            trailing = "${playlist.trackIds.size}",
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                SidebarItem(Icons.Rounded.Settings, "设置", destination == AppDestination.SETTINGS, click { onDestination(AppDestination.SETTINGS) }, pinned = true)
            }
        }
    }
}

@Composable
private fun SidebarSurface(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    when {
        miuixStyle() -> MiuixScope { Column(modifier, content = content) }
        couiStyle() -> CouiScope { Column(modifier, content = content) }
        else -> Column(modifier, content = content)
    }
}

@Composable
private fun SidebarScroll(layout: AppLayout, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    // 只让导航项滚动，设置固定在底部。miuix 的 Rail 自带滚动，外面不能再叠一层。
    if (miuixStyle()) {
        NavigationRail(
            modifier = modifier, expanded = !layout.compactRail, color = Color.Transparent,
            minWidth = 76.dp, expandedWidth = layout.sidebarWidth,
            defaultWindowInsetsPadding = false, showDivider = false, content = content,
        )
    } else if (layout.compactRail) {
        Column(
            modifier.pageVerticalScroll(rememberScrollState()).padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            content = content,
        )
    } else {
        Column(modifier.pageVerticalScroll(rememberScrollState()).padding(horizontal = 12.dp), content = content)
    }
}

@Composable
private fun SidebarLabel(text: String) {
    if (miuixStyle()) {
        SmallTitle(text, modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(horizontal = 24.dp, vertical = 10.dp))
        return
    }
    if (couiStyle()) {
        CouiText(
            modifier = Modifier.padding(start = 14.dp, top = 16.dp, bottom = 8.dp),
            text = text, kind = CouiTextKind.GroupTitle, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    Text(
        text,
        Modifier.padding(start = 10.dp, top = 18.dp, bottom = 6.dp),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SidebarItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit, trailing: String? = null, pinned: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val background by animateColorAsState(if (selected) colors.primary.copy(alpha = .16f) else Color.Transparent, label = "sidebar-bg")
    val ink by animateColorAsState(if (selected) colors.primary else colors.onSurface, label = "sidebar-ink")
    if (miuixStyle()) {
        if (trailing == null && !pinned) {
            NavigationRailItem(selected, onClick, styledVector(icon), label)
        } else {
            // 歌单项额外保留歌曲数量，固定的设置行位于 NavigationRail 滚动区之外。
            top.yukonga.miuix.kmp.basic.BasicComponent(
                modifier = Modifier.padding(horizontal = if (pinned) 0.dp else 12.dp)
                    .clip(softCorner(16.dp)).background(background).semantics { this.selected = selected },
                onClick = onClick, insideMargin = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                startAction = { StyledIcon(icon, null, Modifier.size(24.dp), tint = ink) },
                endActions = { if (trailing != null) Text(trailing, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium) },
            ) {
                top.yukonga.miuix.kmp.basic.Text(text = label, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        return
    }
    if (couiStyle()) {
        com.itos.coui.layout.Item(
            modifier = Modifier.clip(softCorner(18.dp)).background(background).semantics { this.selected = selected },
            icon = { StyledIcon(icon, null, Modifier.size(23.dp), tint = ink) },
            onClick = onClick, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            trailing = {
                if (trailing != null) CouiText(
                    Modifier.padding(start = 6.dp), text = trailing, kind = CouiTextKind.ItemValue,
                    color = colors.onSurfaceVariant,
                )
            },
        ) {
            CouiText(text = label, kind = CouiTextKind.ItemTitle, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        return
    }
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StyledIcon(icon, null, Modifier.size(21.dp), tint = if (selected) colors.primary else colors.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(
            label,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun RailItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    if (miuixStyle()) {
        NavigationRailItem(selected, onClick, styledVector(icon), label, modifier)
        return
    }
    if (couiStyle()) {
        CouiNavItem(icon, label, selected, onClick, modifier.width(68.dp), compact = true)
        return
    }
    val colors = MaterialTheme.colorScheme
    val background by animateColorAsState(if (selected) colors.primary.copy(alpha = .18f) else Color.Transparent, label = "rail-bg")
    Column(
        modifier
            .width(64.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(width = 48.dp, height = 30.dp).clip(RoundedCornerShape(15.dp)).background(background),
            contentAlignment = Alignment.Center,
        ) {
            StyledIcon(icon, label, Modifier.size(21.dp), tint = if (selected) colors.primary else colors.onSurfaceVariant)
        }
        Spacer(Modifier.height(3.dp))
        Text(
            label,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) colors.primary else colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}
