package com.olbyine.music.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import java.time.LocalTime
import java.time.format.DateTimeFormatter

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
            GlassTextButton(destructive = state.active, onClick = {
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
        // 预设方块和自定义输入叠在同一块区域里左右切换：对话框高度不变，不会一边长一边被推着跑
        val custom by animateFloatAsState(
            if (customOpen) 1f else 0f,
            tween(OlbyineTokens.Motion.routeMs, easing = OlbyineTokens.Motion.easeInOut),
            label = "sleep-custom",
        )
        val customShown by remember { androidx.compose.runtime.derivedStateOf { custom > 0f } }
        val slide = with(LocalDensity.current) { 28.dp.toPx() }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            SleepDial(state)
            Spacer(Modifier.height(18.dp))
            Box(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth()
                        .zIndex(if (customOpen) 0f else 2f)
                        .graphicsLayer {
                            alpha = 1f - custom
                            translationX = -slide * custom
                        },
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SLEEP_CHOICES.take(3).forEach { choice ->
                            SleepTile(
                                value = "$choice",
                                unit = "分钟",
                                selected = state.minutes == choice && state.remainingMs > 0L,
                                modifier = Modifier.weight(1f),
                            ) { onPickMinutes(choice); dismissDialog() }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SLEEP_CHOICES.drop(3).forEach { choice ->
                            SleepTile(
                                value = if (choice % 60 == 0) "${choice / 60}" else "$choice",
                                unit = if (choice % 60 == 0) "小时" else "分钟",
                                selected = state.minutes == choice && state.remainingMs > 0L,
                                modifier = Modifier.weight(1f),
                            ) { onPickMinutes(choice); dismissDialog() }
                        }
                        SleepTile(
                            icon = Icons.Rounded.MusicNote,
                            unit = "本曲结束",
                            selected = state.endOfTrack,
                            modifier = Modifier.weight(1f),
                        ) { onEndOfTrack(); dismissDialog() }
                    }
                }
                // 隐藏着的那一层挡住点击，免得透明的输入框 / 方块被点到
                Box(Modifier.matchParentSize().zIndex(1f).pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                })
                Column(
                    Modifier.matchParentSize()
                        .zIndex(if (customOpen) 2f else 0f)
                        .graphicsLayer {
                            alpha = custom
                            translationX = slide * (1f - custom)
                        },
                    verticalArrangement = Arrangement.Center,
                ) {
                    // 转轮等切过来才创建，打开这个弹窗时不多花时间
                    if (LocalGlasmio.current) {
                        if (customOpen || customShown) TimerWheels(
                            hours.toIntOrNull() ?: 0,
                            (minutes.toIntOrNull() ?: 0).coerceAtMost(59),
                            (seconds.toIntOrNull() ?: 0).coerceAtMost(59),
                            { h, m, s -> hours = "$h"; minutes = "$m"; seconds = "$s" },
                            Modifier,
                        )
                    } else Row(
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
                    Spacer(Modifier.height(if (LocalGlasmio.current) 2.dp else 6.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (totalSeconds > 0L) "共 ${sleepLabelText(totalSeconds)} · ${clockAfter(totalSeconds * 1000L)} 暂停" else if (LocalGlasmio.current) "上下转动选择时长" else "时 / 分 / 秒可留空",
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
            Spacer(Modifier.height(8.dp))
            SleepTile(
                icon = if (customOpen) Icons.Rounded.Bedtime else Icons.Rounded.Edit,
                unit = when {
                    customOpen -> "返回常用时长"
                    state.customSeconds > 0L -> "自定义 · ${sleepLabelText(state.customSeconds)}"
                    else -> "自定义时长"
                },
                selected = !customOpen && state.customSeconds > 0L && state.remainingMs > 0L,
                horizontal = true,
                modifier = Modifier.fillMaxWidth(),
            ) { customOpen = !customOpen }
            Spacer(Modifier.height(4.dp))
        }
    }
}

private fun clockAfter(ms: Long): String =
    LocalTime.now().plusSeconds((ms + 999L) / 1000L).format(DateTimeFormatter.ofPattern("HH:mm"))

/** 顶部的倒计时圆环：剩余时间越少，弧越短 */
@Composable
private fun SleepDial(state: com.olbyine.music.MainViewModel.SleepTimerUiState) {
    val colors = MaterialTheme.colorScheme
    val totalMs = when {
        state.minutes > 0 -> state.minutes * 60_000L
        state.customSeconds > 0L -> state.customSeconds * 1000L
        else -> 0L
    }
    val counting = state.remainingMs > 0L && totalMs > 0L
    val target = when {
        counting -> (state.remainingMs.toFloat() / totalMs).coerceIn(0f, 1f)
        state.endOfTrack -> 1f
        else -> 0f
    }
    // 每秒更新一次剩余时间，用一秒的线性动画把两次之间接上，弧是连续往回缩的
    val sweep by animateFloatAsState(
        target,
        animationSpec = if (counting) tween(1000, easing = LinearEasing) else tween(OlbyineTokens.Motion.routeMs, easing = OlbyineTokens.Motion.easeOut),
        label = "sleep-dial",
    )
    val track = colors.onSurface.copy(alpha = .08f)
    val arc = controlAccent()
    Box(Modifier.size(168.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(6.dp)) {
            val stroke = 10.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            if (sweep > 0.001f) {
                drawArc(arc, -90f, 360f * sweep, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
        AnimatedContent(
            targetState = when {
                counting -> 0
                state.endOfTrack -> 1
                else -> 2
            },
            transitionSpec = {
                fadeIn(tween(OlbyineTokens.Motion.standardMs)) togetherWith fadeOut(tween(OlbyineTokens.Motion.quickMs))
            },
            label = "sleep-dial-center",
        ) { mode ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                when (mode) {
                    0 -> {
                        Text(
                            sleepText(state.remainingMs),
                            style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "${clockAfter(state.remainingMs)} 暂停",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    1 -> {
                        StyledIcon(Icons.Rounded.MusicNote, null, Modifier.size(30.dp), tint = arc)
                        Spacer(Modifier.height(6.dp))
                        Text("本曲播完暂停", style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
                    }
                    else -> {
                        StyledIcon(Icons.Rounded.Bedtime, null, Modifier.size(30.dp), tint = colors.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        Text("未开启", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun SleepTile(
    unit: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    value: String? = null,
    icon: ImageVector? = null,
    horizontal: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val background by animateColorAsState(
        if (selected) controlAccent().copy(alpha = .16f) else colors.onSurface.copy(alpha = .05f),
        tween(OlbyineTokens.Motion.standardMs),
        label = "sleep-tile-bg",
    )
    val outline by animateColorAsState(
        if (selected) controlAccent().copy(alpha = .55f) else colors.onSurface.copy(alpha = 0f),
        tween(OlbyineTokens.Motion.standardMs),
        label = "sleep-tile-outline",
    )
    val content = if (selected) controlAccent() else colors.onSurface
    val shape = softCorner(16.dp)
    val base = modifier
        .glassPlate(background, shape = shape, live = false)
        .border(1.dp, outline, shape)
        .clickable(onClick = onClick)
    if (horizontal) {
        Row(base.padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                StyledIcon(icon, null, Modifier.size(18.dp), tint = content)
                Spacer(Modifier.width(10.dp))
            }
            Text(unit, style = MaterialTheme.typography.bodyMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, color = content)
        }
    } else {
        Column(base.height(68.dp).padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (value != null) {
                Text(
                    value,
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = content,
                )
            } else if (icon != null) {
                StyledIcon(icon, null, Modifier.size(22.dp), tint = content)
                Spacer(Modifier.height(4.dp))
            }
            Text(
                unit,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) controlAccent() else colors.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
