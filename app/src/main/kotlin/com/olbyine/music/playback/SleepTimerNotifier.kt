package com.olbyine.music.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.olbyine.music.R

/**
 * 定时关闭期间在通知栏常驻一条倒计时。倒计时用系统的 Chronometer（setChronometerCountDown），
 * 由系统自己走秒，不需要每秒更新通知。
 */
class SleepTimerNotifier(private val context: Context) {
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private var receiver: BroadcastReceiver? = null

    /** 通知上「取消定时」按钮的回调 */
    fun onCancel(action: () -> Unit) {
        receiver?.let { runCatching { context.unregisterReceiver(it) } }
        val created = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = action()
        }
        receiver = created
        ContextCompat.registerReceiver(context, created, IntentFilter(ACTION_CANCEL), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun release() {
        receiver?.let { runCatching { context.unregisterReceiver(it) } }
        receiver = null
        hide()
    }

    /** 倒计时到 endsAt（System.currentTimeMillis 时间）暂停 */
    fun showCountdown(endsAt: Long) {
        post(
            base()
                .setContentTitle("定时关闭")
                .setContentText("倒计时结束后暂停播放")
                .setWhen(endsAt)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .build(),
        )
    }

    /** 播完当前这首暂停：没有固定的结束时间，只显示文字 */
    fun showEndOfTrack(title: String?) {
        post(
            base()
                .setContentTitle("定时关闭")
                .setContentText(if (title.isNullOrBlank()) "本曲播完后暂停播放" else "「$title」播完后暂停播放")
                .setShowWhen(false)
                .build(),
        )
    }

    fun hide() {
        runCatching { manager?.cancel(ID) }
    }

    private fun post(notification: Notification) {
        ensureChannel()
        runCatching { manager?.notify(ID, notification) }
    }

    private fun base(): NotificationCompat.Builder {
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { launch ->
            PendingIntent.getActivity(
                context,
                REQUEST_OPEN,
                launch.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
        val cancel = PendingIntent.getBroadcast(
            context,
            REQUEST_CANCEL,
            Intent(ACTION_CANCEL).setPackage(context.packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_olbyine)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(Notification.CATEGORY_STATUS)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(open)
            .addAction(0, "取消定时", cancel)
    }

    private fun ensureChannel() {
        val manager = manager ?: return
        if (manager.getNotificationChannel(CHANNEL) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "定时关闭", NotificationManager.IMPORTANCE_LOW).apply {
                description = "定时关闭的倒计时"
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            },
        )
    }

    private companion object {
        const val CHANNEL = "sleep_timer"
        const val ID = 0x51EE9
        const val REQUEST_OPEN = 0x51EE0
        const val REQUEST_CANCEL = 0x51EE1
        const val ACTION_CANCEL = "com.olbyine.music.action.CANCEL_SLEEP_TIMER"
    }
}
