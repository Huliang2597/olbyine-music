package com.olbyine.music

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.olbyine.music.ui.AodScreen

/**
 * 息屏显示：播放时熄屏，立刻以纯黑、极低亮度重新点亮，显示时间、歌曲、歌词和播放控制。
 * 在这里再按一次电源键就真正熄屏（直到下次亮屏前都不再点亮）；双击空白处或返回键离开。
 */
class AodActivity : ComponentActivity() {
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    suppressed = true
                    finishQuietly()
                }
                Intent.ACTION_USER_PRESENT -> finishQuietly()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        visible = true
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.BLACK))
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply {
            screenBrightness = AOD_BRIGHTNESS
            // 息屏界面只有缓慢的防烧屏位移，用屏幕支持的不低于 60Hz 的最低刷新率，120Hz 屏能省不少电
            runCatching {
                val rates = windowManager.defaultDisplay.supportedModes.map { it.refreshRate }
                (rates.filter { it >= 59f }.minOrNull())?.let { preferredRefreshRate = it }
            }
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        ContextCompat.registerReceiver(
            this, screenReceiver,
            IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_USER_PRESENT) },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                AodScreen(
                    onWake = ::wake,
                    onIdle = { idle -> setKeepOn(!idle) },
                    onPanel = { open -> setBright(open) },
                )
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        wake()
    }

    /** 离开息屏显示：亮度恢复，回到系统锁屏；开了锁屏播放界面就换成它。 */
    private fun wake() {
        val settings = (application as? OlbyineApplication)?.settings?.settings?.value
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (settings?.lockScreenPlayer == true && keyguard?.isKeyguardLocked == true) {
            runCatching { startActivity(LockScreenActivity.intent(this)) }
        }
        finishQuietly()
    }

    /** 暂停很久后不再强制常亮，交给系统按熄屏时间关掉屏幕（关掉时这里收到熄屏广播随之退出）。 */
    private fun setKeepOn(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** 长按打开歌单 / 播放列表时稍微调亮一点，方便看清再选。 */
    private fun setBright(bright: Boolean) {
        window.attributes = window.attributes.apply { screenBrightness = if (bright) PANEL_BRIGHTNESS else AOD_BRIGHTNESS }
    }

    private fun finishQuietly() {
        if (isFinishing) return
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, android.R.anim.fade_out)
    }

    override fun onDestroy() {
        visible = false
        runCatching { unregisterReceiver(screenReceiver) }
        super.onDestroy()
    }

    companion object {
        private const val AOD_BRIGHTNESS = .04f
        private const val PANEL_BRIGHTNESS = .18f

        @Volatile private var visible = false
        /** 在息屏显示里按了电源键：用户就是想熄屏，下次亮屏之前都不再点亮。 */
        @Volatile private var suppressed = false

        fun shouldShowOnScreenOff(): Boolean = !visible && !suppressed

        /**
         * 系统自带的息屏显示有没有打开。原生 Android 是 doze_always_on；
         * ColorOS / 一加、MIUI、OriginOS、One UI 各有自己的开关名，能读到哪个算哪个，读不到就当没开。
         */
        fun systemAodEnabled(context: Context): Boolean {
            val resolver = context.contentResolver
            fun secure(key: String) = runCatching { android.provider.Settings.Secure.getInt(resolver, key, -1) }.getOrDefault(-1)
            fun system(key: String) = runCatching { android.provider.Settings.System.getInt(resolver, key, -1) }.getOrDefault(-1)
            val secureKeys = listOf("doze_always_on", "Setting_AodEnable", "aod_switch_enable", "aod_mode", "aod_show_state")
            val systemKeys = listOf("Setting_AodEnable", "aod_mode", "aod_switch_enable", "aod_tap_to_show_mode")
            return secureKeys.any { secure(it) == 1 } || systemKeys.any { system(it) == 1 }
        }

        /** 熄屏后屏幕处在低功耗显示（DOZE）状态：说明系统息屏正在显示。 */
        fun systemAodShowing(context: Context): Boolean {
            val display = context.getSystemService(android.hardware.display.DisplayManager::class.java)
                ?.getDisplay(android.view.Display.DEFAULT_DISPLAY) ?: return false
            return display.state == android.view.Display.STATE_DOZE || display.state == android.view.Display.STATE_DOZE_SUSPEND
        }

        fun screenTurnedOn() {
            if (!visible) suppressed = false
        }

        fun intent(context: Context): Intent = Intent(context, AodActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
    }
}
