package com.olbyine.music

import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import com.olbyine.music.tv.LocalTvRefocus
import com.olbyine.music.tv.TvRoot
import com.olbyine.music.tv.TvStore
import com.olbyine.music.ui.boostFrames
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** 电视桌面上的入口：独立的电视界面（顶栏 + 封面行 + 大屏播放页），同时作为手机投放的接收端。 */
class TvActivity : ComponentActivity() {
    private val app: OlbyineApplication get() = application as OlbyineApplication
    private val refocus = androidx.compose.runtime.mutableIntStateOf(0)
    private var screenFocused = false
    private val store: TvStore by viewModels()

    /** 屏幕上没有按钮有焦点时，方向键和确认键先用来找回焦点，免得按了没反应。 */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // 不吞掉按键：万一焦点状态没报上来，按键照样往下传，遥控器不会因此失灵
        if (!screenFocused && event.keyCode in NAVIGATION_KEYS && event.action == KeyEvent.ACTION_DOWN) refocus.intValue++
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        boostFrames()
        if (com.olbyine.music.data.LocalNetwork.allowed()) app.tvReceiver.start()
        else registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
            // 安卓 17 的电视：没有这个权限，手机连不进来
            com.olbyine.music.data.LocalNetwork.answer(ok)
            app.tvReceiver.stop()
            app.tvReceiver.start()
        }.launch(com.olbyine.music.data.LocalNetwork.PERMISSION)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(LocalTvRefocus provides refocus.intValue) {
                    TvRoot(store, onFocusPresence = { screenFocused = it })
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    app.playback.state.map { it.playWhenReady }.distinctUntilChanged(),
                    com.olbyine.music.tv.TvPrefsStore.get(this@TvActivity).state.map { it.keepScreenOn }.distinctUntilChanged(),
                ) { playing, keep -> playing && keep }.distinctUntilChanged().collect { on ->
                    if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        app.tvReceiver.start()
        app.tvReceiver.refreshAddress()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val receiver = app.tvReceiver
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> receiver.remote("toggle")
            KeyEvent.KEYCODE_MEDIA_PLAY -> if (!app.playback.state.value.playWhenReady) receiver.remote("toggle")
            KeyEvent.KEYCODE_MEDIA_PAUSE -> if (app.playback.state.value.playWhenReady) receiver.remote("toggle")
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_CHANNEL_UP -> receiver.remote("next")
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_CHANNEL_DOWN -> receiver.remote("previous")
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> receiver.remote("seekBy", 10_000L)
            KeyEvent.KEYCODE_MEDIA_REWIND -> receiver.remote("seekBy", -10_000L)
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    companion object {
        /** 从电视界面主动进入完整界面时带上，避免又被送回电视界面。 */
        const val EXTRA_FULL_UI = "com.olbyine.music.FULL_UI"

        private val NAVIGATION_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
        )

        /**
         * 是不是电视。小米等国内电视的桌面不认 Android TV 的专用入口，会用手机入口打开应用，
         * 所以不能只靠清单，要在启动时自己判断。
         */
        fun isTelevision(context: Context): Boolean {
            val uiMode = context.getSystemService(UiModeManager::class.java)?.currentModeType
            if (uiMode == Configuration.UI_MODE_TYPE_TELEVISION) return true
            if (context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION) return true
            val pm = context.packageManager
            return pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
                pm.hasSystemFeature("android.software.leanback_only") ||
                !pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
        }
    }
}
