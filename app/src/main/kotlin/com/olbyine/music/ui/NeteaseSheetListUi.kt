package com.olbyine.music.ui

import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.NeteaseClient
import com.olbyine.music.data.NeteaseSheet

@Composable
internal fun NeteaseSheetListScreen(
    client: NeteaseClient,
    songId: Long,
    songTitle: String,
    onBack: () -> Unit,
    onOpen: (NeteaseSheet) -> Unit,
) {
    val (state, retry) = rememberLoad(songId) { client.songSheets(songId) }
    val (song, _) = rememberLoad(songId) {
        if (songId <= 0L) null else runCatching { client.songDetails(listOf(songId)).firstOrNull() }.getOrNull()
    }
    val sheets = state.value.orEmpty()
    val instruments = remember(sheets) {
        listOf("全部") + sheets.flatMap { it.types.ifEmpty { listOfNotNull(it.instrument.takeIf(String::isNotBlank)) } }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    }
    var filter by remember(sheets.size) { mutableStateOf("全部") }
    val shown = if (filter == "全部") sheets else sheets.filter { sheet ->
        sheet.types.contains(filter) || sheet.instrument == filter
    }
    val title = song.value?.title?.takeIf(String::isNotBlank) ?: songTitle
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OlbyineIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack, size = 40.dp, iconSize = 20.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (sheets.isEmpty()) "乐谱" else "乐谱(${sheets.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                if (title.isNotBlank()) {
                    IconStat(androidx.compose.material.icons.Icons.Rounded.MusicNote, title, MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.typography.bodySmall)
                }
            }
        }
        when {
            state.loading && sheets.isEmpty() -> LoadingOrError(true, null, retry, Modifier.weight(1f))
            state.error != null && sheets.isEmpty() -> LoadingOrError(false, state.error, retry, Modifier.weight(1f))
            sheets.isEmpty() -> Box(Modifier.fillMaxSize().weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    "这首歌还没有公开乐谱",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> {
                if (instruments.size > 1) {
                    LazyRow(
                        Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(instruments) { name ->
                            val selected = name == filter
                            Text(
                                name,
                                Modifier.clip(RoundedCornerShape(50))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .92f)
                                        else MaterialTheme.colorScheme.onSurface.copy(alpha = .07f),
                                    )
                                    .clickable { filter = name }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface.copy(alpha = .8f),
                            )
                        }
                    }
                }
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().weight(1f)) {
                val columns = (maxWidth / 232.dp).toInt().coerceIn(2, 5)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 28.dp + LocalOverlayMiniInset.current),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(shown, key = { it.id }) { sheet -> SheetCard(sheet) { onOpen(sheet) } }
                }
                }
            }
        }
    }
}

@Composable
private fun SheetCard(sheet: NeteaseSheet, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .55f))
            .clickable(onClick = onClick)
            .padding(8.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .5f)),
        ) {
            UrlImage(
                sheet.coverUrl,
                Modifier.fillMaxSize(),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        sheet.name,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .34f)))
            Box(
                Modifier.fillMaxSize().background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = .10f),
                        .45f to Color.Black.copy(alpha = .45f),
                        1f to Color.Black.copy(alpha = .78f),
                    ),
                ),
            )
            Text(
                sheet.name,
                Modifier.align(Alignment.Center).padding(horizontal = 10.dp),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val tags = listOfNotNull(
                    sheet.musicKey.takeIf { it.isNotBlank() }?.let { "${it}调" },
                    sheet.difficulty.takeIf { it.isNotBlank() },
                )
                if (tags.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        tags.forEach { tag -> OverlayTag(tag) }
                    }
                }
                val sub = listOfNotNull(
                    sheet.playVersion.takeIf { it.isNotBlank() },
                    sheet.sourceDesc.takeIf { it.isNotBlank() && it != "乐谱" },
                )
                if (sub.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        sub.forEach { tag -> OverlayTag(tag) }
                    }
                }
            }
            Text(
                "${sheet.pageCount}页",
                Modifier.align(Alignment.BottomEnd).padding(10.dp),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = .9f),
            )
        }
        if (sheet.instrument.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                sheet.instrument,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun OverlayTag(text: String) {
    Text(
        text,
        Modifier.clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(alpha = .42f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelMedium,
        color = Color.White,
        maxLines = 1,
    )
}
