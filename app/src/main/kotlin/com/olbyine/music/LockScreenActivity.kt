package com.olbyine.music

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.olbyine.music.ui.LockScreenPlayer
import com.olbyine.music.ui.boostFrames

/**
 * 锁屏播放界面：播放服务在熄屏时拉起，亮屏后盖在系统锁屏上面。
 * 上滑离开时，如果设了密码会先弹出系统解锁；用指纹等方式直接解锁时自动关闭。
 * 单独一个任务栈、不进最近任务，关掉后回到原来的应用，不会把主界面带出来。
 */
class LockScreenActivity : ComponentActivity() {
    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_USER_PRESENT) finishQuietly()
        }
    }

    /** 每次需要把上滑推走的画面拉回原位时 +1：解锁被取消、重新回到前台。 */
    private val resets = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** 这次显示期间系统锁屏确实锁着过（从设置里「全屏预览」打开时没锁，不算）。 */
    private var sawLocked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sawLocked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        // 默认锁竖屏；开了 Expressive（Beta）就跟随系统方向，平板和横屏也能自然重排
        val expressive = (application as? OlbyineApplication)?.settings?.settings?.value?.expressiveBeta == true
        requestedOrientation = if (expressive) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        setShowWhenLocked(true)
        boostFrames()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.navigationBars())
        }
        ContextCompat.registerReceiver(this, unlockReceiver, IntentFilter(Intent.ACTION_USER_PRESENT), ContextCompat.RECEIVER_NOT_EXPORTED)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                LockScreenPlayer(onDismiss = ::dismiss, onFinish = ::finishQuietly, resets = resets)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val locked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        // 锁过、现在已经解开（指纹/人脸/密码解锁时没收到解锁广播或回调）：锁屏页没用了，直接关，
        // 不然解锁后它还盖在最上面，而且停在上滑推走的半透明状态，看起来就是黑屏
        if (sawLocked && !locked) {
            finishQuietly()
            return
        }
        sawLocked = sawLocked || locked
        resets.value++
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // 熄屏时服务再次拉起同一个实例：画面回到原位
        resets.value++
    }

    /** 上滑离开：没锁就直接关；锁着就请求系统解锁，取消解锁时留在这里。 */
    private fun dismiss() {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard == null || !keyguard.isKeyguardLocked) {
            finishQuietly()
            return
        }
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = finishQuietly()
            override fun onDismissCancelled() { resets.value++ }
            override fun onDismissError() { resets.value++ }
        })
    }

    private fun finishQuietly() {
        if (isFinishing) return
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, android.R.anim.fade_out)
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(unlockReceiver) }
        super.onDestroy()
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, LockScreenActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
    }
}
