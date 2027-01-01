package com.olbyine.music.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.NeteaseClient
import com.olbyine.music.data.NeteaseSong

private val LX_LEVELS = setOf("standard", "higher", "exhigh", "lossless", "hires")

@Composable
internal fun NeteaseDownloadDialog(
    song: NeteaseSong,
    defaultLevel: String,
    saveLyrics: Boolean,
    location: String,
    onDismiss: () -> Unit,
    /** 洛雪歌曲：只列洛雪有的几档音质 */
    lx: Boolean = false,
    title: String = "下载「${song.title}」",
    onPick: (String) -> Unit,
) {
    val haptics = rememberHaptics()
    OlbyineDialog(
        onDismissRequest = onDismiss,
        title = title,
        confirmButton = { GlassTextButton(onClick = onDismiss) { Text("取消") } },
    ) {
        Column(Modifier.heightIn(max = 420.dp).pageVerticalScroll(rememberScrollState())) {
            Text(
                listOf(song.artist, song.album).filter(String::isNotBlank).joinToString(" · ") +
                    "　·　保存到 " + location +
                    if (saveLyrics) "（含 .lrc 歌词）" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            val levels = if (lx) NeteaseClient.QUALITIES.filter { it.first in LX_LEVELS } else NeteaseClient.QUALITIES
            val preselected = if (levels.any { it.first == defaultLevel }) defaultLevel else levels.last().first
            levels.forEach { (level, label) ->
                val selected = level == preselected
                // iOS 的单选列表只在末尾打勾，整行不变色
                val ios = iosLook()
                val marked = selected && !ios
                LibraryListRow(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (marked) MaterialTheme.colorScheme.primary.copy(alpha = .10f) else androidx.compose.ui.graphics.Color.Transparent,
                        )
                        .clickable {
                            haptics.tick(com.olbyine.music.data.HapticArea.MENUS)
                            onPick(level)
                        },
                    PaddingValues(horizontal = 8.dp, vertical = 11.dp),
                ) {
                    StyledIcon(
                        Icons.Rounded.FileDownload,
                        null,
                        Modifier.size(18.dp),
                        tint = if (marked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        label,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (marked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (ios) IosCheckMark(selected)
                    else if (selected) {
                        androidx.compose.foundation.layout.Box(
                            Modifier.size(20.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = .16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            StyledIcon(Icons.Rounded.Check, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                if (lx) "按「播放音源」的设置取歌；自动时优先用洛雪自定义源，取不到再用网易云里的同一首或内置直链（最高 320k）。"
                else "高于账号权益的音质会自动降级到可用的最高音质。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 下载过的歌再次下载时的询问；点空白处关闭等于跳过 */
@Composable
internal fun DuplicateDownloadDialog(
    prompt: com.olbyine.music.DuplicateDownloadPrompt,
    onDecide: (downloadAgain: Boolean) -> Unit,
) {
    val single = prompt.songs.singleOrNull()
    // 先记下选择，等弹窗收起动画走完再回调
    val again = androidx.compose.runtime.remember { booleanArrayOf(false) }
    OlbyineDialog(
        onDismissRequest = { onDecide(again[0]) },
        title = if (single != null) "这首歌已经下载过" else "${prompt.songs.size} 首歌已经下载过",
        confirmButton = {
            val close = LocalGlassDialogDismiss.current ?: { onDecide(again[0]) }
            GlassTextButton(onClick = { again[0] = true; close() }) { Text("重新下载") }
        },
        dismissButton = {
            val close = LocalGlassDialogDismiss.current ?: { onDecide(false) }
            GlassTextButton(onClick = close) { Text("跳过") }
        },
    ) {
        Column(Modifier.heightIn(max = 320.dp).pageVerticalScroll(rememberScrollState())) {
            prompt.songs.take(20).forEach { song ->
                Text(
                    listOf(song.title, song.artist).filter(String::isNotBlank).joinToString(" · "),
                    Modifier.padding(vertical = 3.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (prompt.songs.size > 20) Text(
                "等 ${prompt.songs.size} 首",
                Modifier.padding(vertical = 3.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "要跳过吗？重新下载会另存一份，原来的文件保留。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
