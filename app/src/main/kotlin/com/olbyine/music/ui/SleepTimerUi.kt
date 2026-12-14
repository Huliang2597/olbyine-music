package com.olbyine.music.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp

internal fun sleepText(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    val minutes = total / 60L
    val seconds = total % 60L
    return if (minutes >= 60L) "%d:%02d:%02d".format(minutes / 60L, minutes % 60L, seconds)
    else "%d:%02d".format(minutes, seconds)
}

private val SLEEP_CHOICES = listOf(15, 30, 45, 60, 90)

internal fun sleepLabelText(seconds: Long): String {
    val h = seconds / 3600L
    val m = seconds % 3600L / 60L
    val s = seconds % 60L
    return buildList {
        if (h > 0L) add("$h 小时")
        if (m > 0L) add("$m 分")
        if (s > 0L) add("$s 秒")
    }.joinToString(" ")
}

@Composable
internal fun SleepTimerSheet(
    state: com.olbyine.music.MainViewModel.SleepTimerUiState,
    onPickMinutes: (Int) -> Unit,
    onPickSeconds: (Long) -> Unit,
    onEndOfTrack: () -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    OlbyineDialog(
        onDismissRequest = onDismiss,
        title = "定时关闭",
        confirmButton = {
            val animatedDismiss = LocalGlassDialogDismiss.current ?: onDismiss
            GlassTextButton(onClick = {
                if (state.active) onClear()
                animatedDismiss()
            }) {
                Text(if (state.active) "关闭定时" else "取消")
            }
        },
    ) {
        val dismissDialog = LocalGlassDialogDismiss.current ?: onDismiss
        var customOpen by remember { mutableStateOf(false) }
        var hours by remember { mutableStateOf(if (state.customSeconds >= 3600L) (state.customSeconds / 3600L).toString() else "") }
        var minutes by remember { mutableStateOf(if (state.customSeconds > 0L) (state.customSeconds % 3600L / 60L).toString().takeIf { it != "0" } ?: "" else "") }
        var seconds by remember { mutableStateOf(if (state.customSeconds > 0L) (state.customSeconds % 60L).toString().takeIf { it != "0" } ?: "" else "") }
        val totalSeconds = (hours.toIntOrNull() ?: 0) * 3600L + (minutes.toIntOrNull() ?: 0) * 60L + (seconds.toIntOrNull() ?: 0)
        Column(Modifier.fillMaxWidth()) {
            Text(
                when {
                    state.endOfTrack -> "正在播放的这首结束后会自动暂停"
                    state.remainingMs > 0L -> "还剩 ${sleepText(state.remainingMs)}，到点自动暂停播放"
                    else -> "选一个时长，到点自动暂停播放"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            SLEEP_CHOICES.forEach { minutes ->
                SleepRow(
                    title = "$minutes 分钟",
                    selected = state.minutes == minutes && state.remainingMs > 0L,
                    onClick = { onPickMinutes(minutes); dismissDialog() },
                )
            }
            SleepRow(
                title = if (state.customSeconds > 0L) "自定义 · ${sleepLabelText(state.customSeconds)}" else "自定义（时 / 分 / 秒）",
                selected = state.customSeconds > 0L,
                icon = Icons.Rounded.Edit,
                onClick = { customOpen = !customOpen },
            )
            if (customOpen) {
                Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GlassTextField(
                            value = hours,
                            onValueChange = { input -> hours = input.filter { it.isDigit() }.take(4) },
                            label = "时",
                            modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                        GlassTextField(
                            value = minutes,
                            onValueChange = { input -> minutes = input.filter { it.isDigit() }.take(2) },
                            label = "分",
                            modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                        GlassTextField(
                            value = seconds,
                            onValueChange = { input -> seconds = input.filter { it.isDigit() }.take(2) },
                            label = "秒",
                            modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (totalSeconds > 0L) "共 ${sleepLabelText(totalSeconds)}" else "时 / 分 / 秒可留空",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        GlassTextButton(
                            onClick = { onPickSeconds(totalSeconds); dismissDialog() },
                            enabled = totalSeconds >= 1L,
                        ) { Text("开始") }
                    }
                }
            }
            SleepRow(
                title = "播完当前歌曲",
                selected = state.endOfTrack,
                icon = Icons.Rounded.MusicNote,
                onClick = { onEndOfTrack(); dismissDialog() },
            )
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun SleepRow(
    title: String,
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Rounded.Bedtime,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = if (selected) colors.primary else colors.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(
            title,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) colors.primary else colors.onSurface,
        )
        if (selected) {
            Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = colors.primary)
        }
    }
}
