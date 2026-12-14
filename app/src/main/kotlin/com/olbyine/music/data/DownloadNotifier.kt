package com.olbyine.music.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat

class DownloadNotifier(private val context: Context) {
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private val running = LinkedHashMap<Long, String>()

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL, "下载", NotificationManager.IMPORTANCE_LOW).apply {
            description = "网易云歌曲下载进度"
            setShowBadge(false)
        }
        manager?.createNotificationChannel(channel)
    }

    private fun idOf(songId: Long): Int = (ID_BASE + (songId and 0x7FFFFFFFFFFFFFFFL) % ID_SPAN).toInt()

    fun progress(songId: Long, title: String, written: Long, total: Long) {
        ensureChannel()
        running[songId] = title
        val percent = if (total > 0L) ((written * 100) / total).toInt().coerceIn(0, 100) else -1
        val finishing = total > 0L && written >= total
        val text = when {
            finishing -> "正在写入标签与封面…"
            percent >= 0 -> "$percent% · ${formatSize(written)} / ${formatSize(total)}"
            else -> formatSize(written)
        }
        val notification = base()
            .setContentTitle(if (finishing) "正在处理 · $title" else "正在下载 · $title")
            .setContentText(text)
            .setProgress(if (total > 0L) 100 else 0, if (percent >= 0) percent else 0, total <= 0L)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        runCatching { manager?.notify(idOf(songId), notification) }
        updateSummary()
    }

    fun paused(songId: Long, title: String, bytes: Long) {
        ensureChannel()
        running.remove(songId)
        val notification = base()
            .setContentTitle("已暂停 · $title")
            .setContentText(formatSize(bytes) + "，可在下载管理里继续")
            .setOngoing(false)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, false)
            .build()
        runCatching { manager?.notify(idOf(songId), notification) }
        updateSummary()
    }

    fun done(songId: Long, title: String, summary: String) {
        ensureChannel()
        running.remove(songId)
        val notification = base()
            .setContentTitle("下载完成 · $title")
            .setContentText(summary)
            .setOngoing(false)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, false)
            .build()
        runCatching { manager?.notify(idOf(songId), notification) }
        updateSummary()
    }

    fun failed(songId: Long, title: String, reason: String) {
        ensureChannel()
        running.remove(songId)
        val notification = base()
            .setContentTitle("下载失败 · $title")
            .setContentText(reason)
            .setOngoing(false)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, false)
            .build()
        runCatching { manager?.notify(idOf(songId), notification) }
        updateSummary()
    }

    fun cancel(songId: Long) {
        running.remove(songId)
        runCatching { manager?.cancel(idOf(songId)) }
        updateSummary()
    }

    fun cancelAll() {
        running.clear()
        runCatching { manager?.cancelAll() }
    }

    private fun updateSummary() {
        if (running.isEmpty()) {
            runCatching { manager?.cancel(SUMMARY_ID) }
            return
        }
        val style = NotificationCompat.InboxStyle()
        running.values.take(5).forEach { style.addLine(it) }
        if (running.size > 5) style.setSummaryText("还有 ${running.size - 5} 个")
        val summary = base()
            .setContentTitle("正在下载 ${running.size} 首")
            .setContentText(running.values.first())
            .setStyle(style)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setGroupSummary(true)
            .setProgress(0, 0, true)
            .build()
        runCatching { manager?.notify(SUMMARY_ID, summary) }
    }

    private fun base(): NotificationCompat.Builder =
        NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .setGroup(GROUP)
            .setCategory(Notification.CATEGORY_PROGRESS)

    private fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = listOf("B", "KB", "MB", "GB")
        var value = bytes.toDouble()
        var unit = 0
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        return if (unit == 0) "$bytes B" else String.format(java.util.Locale.US, "%.1f %s", value, units[unit])
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val GROUP = "com.olbyine.music.DOWNLOADS"
        private const val SUMMARY_ID = 99_999
        private const val ID_BASE = 100_000L
        private const val ID_SPAN = 100_000L
    }
}
