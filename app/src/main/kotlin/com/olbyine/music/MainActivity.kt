package com.olbyine.music

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.olbyine.music.data.SpotifyRepository
import com.olbyine.music.ui.OlbyineApp
import com.olbyine.music.ui.boostFrames
import com.olbyine.music.ui.prepareShaders
import com.olbyine.music.ui.OlbyineTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && opensTvScreen(intent)) {
            startActivity(Intent(this, TvActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
            return
        }
        enableEdgeToEdge()
        boostFrames()
        prepareShaders((application as OlbyineApplication).settings.settings.value)
        // 系统把后台的界面收走后又恢复，或是点播放通知、小组件进来，都算「回来看看」
        val returning = savedInstanceState != null || intent?.action == ACTION_OPEN_PLAYER
        if (savedInstanceState == null) handleRedirect(intent)
        viewModel.onLaunched(returning)
        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val lyrics by viewModel.parsedLyrics.collectAsStateWithLifecycle()
            OlbyineTheme(
                themeMode = state.settings.themeMode,
                artworkColors = state.artworkColors.takeIf { state.currentTrack != null },
                useWallpaper = !state.settings.dynamicAccentEnabled,
                style = state.settings.uiStyle,
                animeTheme = state.settings.animeTheme,
                themeAccent = if (state.settings.themeDesignId.isNotBlank()) state.settings.themeAccent else 0L,
                expressive = state.settings.expressiveBeta,
                legacy = state.settings.legacyGlassRenderer,
            ) {
                OlbyineApp(state = state, lyrics = lyrics, viewModel = viewModel)
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent?): Boolean {
        if (com.olbyine.music.playback.usb.UsbAudioDriver.isReady) {
            when (keyCode) {
                android.view.KeyEvent.KEYCODE_VOLUME_UP -> {
                    com.olbyine.music.playback.usb.UsbAudioDriver.nudgeVolume(1)
                    return true
                }
                android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    com.olbyine.music.playback.usb.UsbAudioDriver.nudgeVolume(-1)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onResume() {
        super.onResume()
        com.olbyine.music.playback.FloatingLyrics.appInFront = true
        com.olbyine.music.playback.FloatingLyrics.active?.refresh()
        com.olbyine.music.playback.usb.UsbAudioDriver.ensureAttached()
    }

    override fun onPause() {
        super.onPause()
        com.olbyine.music.playback.FloatingLyrics.appInFront = false
        com.olbyine.music.playback.FloatingLyrics.active?.refresh()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (opensTvScreen(intent)) {
            startActivity(Intent(this, TvActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        handleRedirect(intent)
    }

    /** 电视上从桌面图标或媒体通知进来时，改去电视界面；从电视界面点「打开完整界面」进来的不拦。 */
    private fun opensTvScreen(intent: Intent?): Boolean {
        if (intent?.getBooleanExtra(TvActivity.EXTRA_FULL_UI, false) == true) return false
        val action = intent?.action
        if (action != null && action != Intent.ACTION_MAIN && action != ACTION_OPEN_PLAYER) return false
        return TvActivity.isTelevision(this)
    }

    private fun handleRedirect(intent: Intent?) {
        if (intent?.action == ACTION_OPEN_PLAYER) {
            viewModel.navigateTo(AppDestination.NOW_PLAYING)
            intent.action = Intent.ACTION_MAIN
            return
        }
        val data = intent?.data ?: return
        if (data.toString().startsWith(SpotifyRepository.REDIRECT_URI)) {
            viewModel.completeSpotifyLogin(data)
            intent.data = null
        }
    }

    companion object {
        const val ACTION_OPEN_PLAYER = "com.olbyine.music.OPEN_PLAYER"

        fun openPlayerIntent(context: android.content.Context): android.app.PendingIntent = android.app.PendingIntent.getActivity(
            context,
            0x4C59,
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN_PLAYER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
