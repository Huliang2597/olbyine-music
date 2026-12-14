package com.olbyine.music.ui

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.olbyine.music.MainViewModel
import com.olbyine.music.diagnostics.DiagnosticLogs
import com.olbyine.music.diagnostics.DiagnosticSnapshot
import com.olbyine.music.diagnostics.DiagnosticStopReason
import com.olbyine.music.diagnostics.VerboseLog
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun DiagnosticPage(viewModel: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snapshot by DiagnosticLogs.state.collectAsStateWithLifecycle()
    val detailed by DiagnosticLogs.detailed.collectAsStateWithLifecycle()
    var updating by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<ByteArray?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val payload = pendingExport
        pendingExport = null
        if (uri == null) {
            exporting = false
            viewModel.showMessage("已取消保存")
            return@rememberLauncherForActivityResult
        }
        exporting = true
        scope.launch {
            try {
                val bytes = payload ?: DiagnosticLogs.export()
                if (bytes == null || bytes.isEmpty()) throw IOException()
                withContext(Dispatchers.IO) {
                    val stream = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
                    stream.use { it.write(bytes) }
                }
                viewModel.showMessage("日志文件已保存")
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                viewModel.showMessage("未能保存日志文件，请重试")
            } finally {
                exporting = false
            }
        }
    }

    SettingsGroup("") {
        Text(
            "遇到播放或音频输出问题时，可开启记录，重现问题后保存日志以便反馈。",
            Modifier.fillMaxWidth().padding(16.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    SettingsGroup("") {
        SettingSwitch(
            Icons.Rounded.BugReport,
            "启用日志记录",
            "重新开启会替换上一轮记录",
            snapshot.recording,
        ) { checked ->
            if (updating || exporting || checked == DiagnosticLogs.state.value.recording) return@SettingSwitch
            updating = true
            scope.launch {
                try {
                    val result = if (checked) DiagnosticLogs.start() else DiagnosticLogs.stop()
                    if (result.reason == DiagnosticStopReason.IO_ERROR) {
                        viewModel.showMessage("无法读写日志，请检查可用空间后重试")
                    } else {
                        viewModel.showMessage(if (result.recording) "正在记录，可以重现问题了" else "记录已结束，仍可保存本轮日志")
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    viewModel.showMessage("未能更新记录状态，请重试")
                } finally {
                    updating = false
                }
            }
        }
    }
    SettingsGroup("") {
        SettingSwitch(
            Icons.Rounded.Description,
            "详细字段",
            "记录歌名、歌手、专辑、文件路径、链接与异常原文",
            detailed,
        ) { checked -> DiagnosticLogs.setDetailed(context, checked) }
    }
    SettingsGroup("") {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("本次记录", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(
                diagnosticStatusText(snapshot),
                style = MaterialTheme.typography.bodyMedium,
                color = if (snapshot.recording) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "占用空间：${Formatter.formatShortFileSize(context, snapshot.bytes.coerceAtLeast(0L))}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (snapshot.startedAtMs > 0L) {
                val startedAt = remember(snapshot.startedAtMs) {
                    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(snapshot.startedAtMs))
                }
                Text(
                    "记录始于：$startedAt",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        GroupDivider()
        LinkRow(
            Icons.Rounded.FileDownload,
            "保存日志文件",
            if (exporting) "正在准备文件…" else "导出为 TXT，便于反馈问题",
        ) {
            if (updating || exporting) return@LinkRow
            if (DiagnosticLogs.state.value.bytes <= 0L) {
                viewModel.showMessage("还没有可保存的记录")
                return@LinkRow
            }
            exporting = true
            scope.launch {
                try {
                    val bytes = DiagnosticLogs.export()
                    if (bytes == null || bytes.isEmpty()) {
                        viewModel.showMessage(
                            if (DiagnosticLogs.state.value.bytes <= 0L && DiagnosticLogs.state.value.reason != DiagnosticStopReason.IO_ERROR) {
                                "还没有可保存的记录"
                            } else {
                                "未能保存日志文件，请重试"
                            },
                        )
                        exporting = false
                        return@launch
                    }
                    pendingExport = bytes
                    val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                    exportLauncher.launch("olbyine-diagnostic-$timestamp.txt")
                } catch (error: CancellationException) {
                    pendingExport = null
                    exporting = false
                    throw error
                } catch (_: Exception) {
                    pendingExport = null
                    exporting = false
                    viewModel.showMessage("未能保存日志文件，请重试")
                }
            }
        }
    }
}

private fun diagnosticStatusText(snapshot: DiagnosticSnapshot): String = when {
    snapshot.recording -> "正在记录"
    snapshot.reason == DiagnosticStopReason.IO_ERROR -> "日志读写异常"
    snapshot.reason == DiagnosticStopReason.EXPIRED -> "已到达记录时限"
    snapshot.startedAtMs > 0L || snapshot.bytes > 0L || snapshot.reason == DiagnosticStopReason.MANUAL -> "记录已结束"
    else -> "尚未生成记录"
}
