package com.olbyine.lockcard

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** 助手唯一的一页：说清楚它是什么、允许通知、卸载。 */
class SetupActivity : Activity() {
    private lateinit var allow: Button
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(32), dp(24), dp(32))
        }
        column.text(getString(R.string.app_name), 26f, bold = true)
        status = column.text("", 15f, top = 8)
        column.text(
            "这是 Olbyine 的助手，不是${borrowed()}。ColorOS 只给系统名单里的播放器显示锁屏歌词，认的是应用包名，" +
                "所以它借用了名单里的 $packageName。",
            15f, top = 20,
        )
        column.text(
            "它只把 Olbyine 正在播放的歌名、封面、歌词和按钮转给系统锁屏。没有联网权限，也不读取别的内容。",
            15f, top = 12,
        )
        allow = column.button("允许通知", 24) { allowNotifications() }
        column.button("打开 Olbyine", 8) { openPlayer() }
        column.text("锁屏上没有出现？", 17f, bold = true, top = 28)
        column.text(
            "在应用设置里给它允许自启动、关联启动和后台运行，再回到 Olbyine 切到下一首，然后锁屏看看。",
            15f, top = 8,
        )
        column.button("打开应用设置", 12) { appSettings() }
        column.text("不用了", 17f, bold = true, top = 28)
        column.text("直接卸载就行，不影响 Olbyine 的登录和歌曲。要装正版${borrowed()}，也得先卸载它。", 15f, top = 8)
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(column)
        })
        if (!notificationsOn()) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    private fun refresh() {
        val on = notificationsOn()
        allow.isEnabled = !on
        allow.text = if (on) "通知已允许" else "允许通知"
        status.text = when {
            !on -> "还差一步：允许通知，锁屏卡片是用通知发出来的"
            !playerInstalled() -> "没有找到 Olbyine，先装上播放器"
            else -> "已准备好。在 Olbyine 里放首歌，然后锁屏"
        }
    }

    private fun notificationsOn(): Boolean = getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    private fun playerInstalled(): Boolean = runCatching { packageManager.getPackageInfo(PLAYER, 0) }.isSuccess

    private fun allowNotifications() {
        val permission = Manifest.permission.POST_NOTIFICATIONS
        // 拒绝过两次系统就不再弹窗，只能去通知设置里开
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED && shouldShowRequestPermissionRationale(permission)) {
            requestPermissions(arrayOf(permission), 1)
        } else {
            open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    private fun openPlayer() =
        open(Intent(Intent.ACTION_MAIN).setComponent(ComponentName(PLAYER, "$PLAYER.MainActivity")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private fun appSettings() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))

    private fun open(intent: Intent) {
        runCatching { startActivity(intent) }
    }

    private fun borrowed(): String = when (packageName) {
        "com.kugou.android" -> "酷狗音乐"
        "com.tencent.qqmusic" -> " QQ 音乐"
        else -> "网易云音乐"
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun LinearLayout.text(value: String, size: Float, bold: Boolean = false, top: Int = 0): TextView {
        val view = TextView(context).apply {
            text = value
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            setLineSpacing(0f, 1.25f)
            if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        addView(view, row(top))
        return view
    }

    private fun LinearLayout.button(value: String, top: Int, onClick: () -> Unit): Button {
        val view = Button(context).apply {
            text = value
            setOnClickListener { onClick() }
        }
        addView(view, row(top))
        return view
    }

    private fun row(top: Int) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }

    private companion object {
        const val PLAYER = "com.olbyine.music"
    }
}
