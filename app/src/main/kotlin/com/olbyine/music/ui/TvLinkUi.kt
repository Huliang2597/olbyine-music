package com.olbyine.music.ui

import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.olbyine.music.link.TvDevice
import com.olbyine.music.link.TvLinkController
import com.olbyine.music.link.TvLinkState

internal val LocalTvLink = staticCompositionLocalOf<TvLinkController?> { null }

@Composable
internal fun rememberTvLink(): TvLinkController {
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember(context) { (context.applicationContext as com.olbyine.music.OlbyineApplication).tvLink }
}

/** 包在整个界面外面：提供投屏控制器，需要时弹出「投到电视」面板。 */
@Composable
internal fun TvLinkHost(controller: TvLinkController, content: @Composable () -> Unit) {
    val state by controller.state.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    // 面板关着时断开了（比如电视关机），用一条提示告诉用户
    androidx.compose.runtime.LaunchedEffect(state.error, state.panel) {
        val error = state.error
        if (error != null && !state.panel) {
            android.widget.Toast.makeText(context, error, android.widget.Toast.LENGTH_LONG).show()
            controller.dismissError()
        }
    }
    CompositionLocalProvider(LocalTvLink provides controller) {
        content()
        if (state.panel) TvLinkDialog(controller, state)
    }
}

@Composable
private fun TvLinkDialog(controller: TvLinkController, state: TvLinkState) {
    var manual by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    val colors = MaterialTheme.colorScheme
    GlassDialog(
        onDismissRequest = { controller.showPanel(false) },
        title = "投到电视",
        confirmButton = {
            val dismiss = LocalGlassDialogDismiss.current ?: { controller.showPanel(false) }
            GlassTextButton(onClick = dismiss) { Text("关闭") }
        },
        text = {
            val maxHeight = (LocalConfiguration.current.screenHeightDp.dp * .62f).coerceIn(200.dp, 560.dp)
            Column(
                Modifier.fillMaxWidth().heightIn(max = maxHeight).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val connected = state.connected
                val pairing = state.needCode
                when {
                    connected != null -> {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.primary.copy(alpha = .12f)).padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.CastConnected, null, tint = colors.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("正在投放到「${connected.name}」", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    when {
                                        state.tvBuffering -> "电视正在缓冲…"
                                        state.tvPlaying -> "电视正在播放，手机已静音"
                                        else -> "电视已暂停"
                                    },
                                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                                )
                            }
                        }
                        Text("切歌、拖进度、换队列都在手机上照常操作，电视会跟着走；电视遥控器也能暂停和切歌。",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PillButton("音量 −", { controller.tvVolume(false) }, Modifier.weight(1f), icon = Icons.AutoMirrored.Rounded.VolumeDown, style = PillStyle.TONAL)
                            PillButton("音量 +", { controller.tvVolume(true) }, Modifier.weight(1f), icon = Icons.AutoMirrored.Rounded.VolumeUp, style = PillStyle.TONAL)
                        }
                        val linkContext = androidx.compose.ui.platform.LocalContext.current
                        val neteaseSignedIn = remember { (linkContext.applicationContext as com.olbyine.music.OlbyineApplication).netease.signedIn }
                        var synced by remember { mutableStateOf(false) }
                        if (neteaseSignedIn) {
                            PillButton(
                                if (synced) "已发送，电视上会显示结果" else "把网易云登录同步到电视",
                                { synced = controller.syncNeteaseLogin() },
                                Modifier.fillMaxWidth(), icon = Icons.Rounded.Cloud, style = PillStyle.TONAL,
                            )
                        }
                        PillButton("断开，回到手机播放", controller::disconnect, Modifier.fillMaxWidth(), icon = Icons.Rounded.LinkOff, style = PillStyle.OUTLINED)
                    }
                    pairing != null -> {
                        Text("第一次连接「${pairing.name}」需要配对。请输入电视屏幕上显示的四位配对码。", style = MaterialTheme.typography.bodyMedium)
                        GlassTextField(
                            code, { value -> code = value.filter(Char::isDigit).take(4) }, "配对码",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        )
                        state.error?.let { TvLinkError(it) }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PillButton("取消", { code = ""; controller.cancelCode() }, Modifier.weight(1f), style = PillStyle.TONAL)
                            PillButton("配对", { controller.connect(pairing, code); code = "" }, Modifier.weight(1f), enabled = code.length == 4)
                        }
                    }
                    else -> {
                        Text("电视上需要安装 Olbyine 并打开，手机和电视连在同一个 Wi-Fi 下。", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("附近的电视", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            if (state.searching) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        }
                        if (state.devices.isEmpty()) {
                            Text(if (state.searching) "正在搜索…" else "没有找到电视，可以用下面的地址手动连接。",
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                        state.devices.forEach { device -> TvDeviceRow(device, connecting = state.connecting?.id == device.id) { controller.connect(device) } }
                        state.connecting?.takeIf { connecting -> state.devices.none { it.id == connecting.id } }?.let { TvDeviceRow(it, connecting = true) {} }
                        state.error?.let { TvLinkError(it) }
                        Text("手动连接", style = MaterialTheme.typography.titleSmall)
                        GlassTextField(manual, { manual = it.trim() }, "电视上显示的地址，如 192.168.1.20:41234",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                        PillButton("连接", { controller.connectManual(manual) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Cast,
                            style = PillStyle.TONAL, enabled = manual.contains(':') && state.connecting == null)
                    }
                }
            }
        },
    )
}

@Composable
private fun TvDeviceRow(device: TvDevice, connecting: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colors.onSurface.copy(alpha = .05f))
            .clickable(enabled = !connecting, onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Tv, null, tint = colors.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(device.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(device.address, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (connecting) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
    }
}

@Composable
private fun TvLinkError(message: String) {
    val colors = MaterialTheme.colorScheme
    Text(
        message, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.error.copy(alpha = .1f)).padding(10.dp),
        style = MaterialTheme.typography.bodySmall, color = colors.error,
    )
}
