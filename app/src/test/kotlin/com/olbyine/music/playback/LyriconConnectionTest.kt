package com.olbyine.music.playback

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.media.session.PlaybackState
import android.os.Looper
import android.os.SharedMemory
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import com.olbyine.music.data.LyricsDocument
import com.olbyine.music.data.UserSettings
import io.github.proify.lyricon.provider.IProviderBinder
import io.github.proify.lyricon.provider.IRemotePlayer
import io.github.proify.lyricon.provider.IRemoteService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/** 按词幕源码里 CentralReceiver 的做法模拟它在系统界面里的服务 */
private class FakeCentral(private val context: Context, private val accept: Boolean = true) : BroadcastReceiver() {
    val songs = ArrayList<ByteArray?>()
    val states = ArrayList<PlaybackState?>()
    var registrations = 0

    private val player = object : IRemotePlayer.Stub() {
        override fun setSong(bytes: ByteArray?) { synchronized(songs) { songs += bytes } }
        override fun setPlaybackState(playing: Boolean) = Unit
        override fun seekTo(position: Long) = Unit
        override fun sendText(text: String?) = Unit
        override fun setPositionUpdateInterval(interval: Int) = Unit
        override fun setDisplayTranslation(shown: Boolean) = Unit
        override fun getPositionMemory(): SharedMemory? = null
        override fun setDisplayRoma(shown: Boolean) = Unit
        override fun setPlaybackState2(state: PlaybackState?) { synchronized(states) { states += state } }
    }

    override fun onReceive(receiver: Context, intent: Intent) {
        val raw = intent.getBundleExtra("bundle")?.getBinder("binder") ?: return
        val binder = IProviderBinder.Stub.asInterface(raw)
        val info = binder.providerInfo ?: return
        assertTrue(String(info).contains(context.packageName))
        if (!accept) return
        registrations++
        binder.onRegistrationCallback(object : IRemoteService.Stub() {
            override fun getPlayer(): IRemotePlayer = this@FakeCentral.player
            override fun disconnect() = Unit
        })
    }

    fun start() {
        context.registerReceiver(this, IntentFilter("io.github.proify.lyricon.lyric.bridge.REGISTER_PROVIDER"), Context.RECEIVER_EXPORTED)
        context.sendBroadcast(Intent("io.github.proify.lyricon.lyric.bridge.CENTRAL_BOOT_COMPLETED"))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, application = Application::class)
class LyriconConnectionTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val output = LyriconOutput(context)
    private val settings = UserSettings(lyriconLyrics = true)
    private val player = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
        when (method.name) {
            "getCurrentMediaItem" -> MediaItem.Builder().setMediaId("id").build()
            "getDuration" -> 60_000L
            "getCurrentPosition" -> 1_000L
            "getPlayWhenReady", "isPlaying" -> true
            "getPlaybackState" -> Player.STATE_READY
            "getPlaybackParameters" -> PlaybackParameters.DEFAULT
            else -> error(method.name)
        }
    } as Player

    @After
    fun stop() = output.stop()

    private fun sync() = output.sync(player, LyricsDocument.Empty, settings)

    private fun waitFor(timeoutMs: Long = 8_000L, done: () -> Boolean) {
        val end = System.nanoTime() + timeoutMs * 1_000_000
        while (!done() && System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        assertTrue("现在是 ${LyriconOutput.status.value}", done())
    }

    private fun install(version: String) =
        shadowOf(context.packageManager).installPackage(PackageInfo().apply { packageName = "io.github.proify.lyricon"; versionName = version })

    @Test
    fun connectsAndSendsTheSong() {
        val central = FakeCentral(context).apply { start() }
        sync()
        waitFor { LyriconOutput.status.value.link == LyriconLink.CONNECTED }
        waitFor { synchronized(central.songs) { central.songs.any { it != null } } && synchronized(central.states) { central.states.any { it?.state == PlaybackState.STATE_PLAYING } } }
        assertEquals(1, central.registrations)
    }

    @Test
    fun connectsWhenServiceStartsLater() {
        install("1.0.30-beta5")
        sync()
        waitFor { LyriconOutput.status.value.link.failed }
        assertEquals(LyriconStatus(LyriconLink.NO_REPLY, "1.0.30-beta5"), LyriconOutput.status.value)
        // 重启系统界面后，不换歌、不重新播放也要自己连上
        val central = FakeCentral(context).apply { start() }
        waitFor(3_000L) { LyriconOutput.status.value.link == LyriconLink.CONNECTED }
        waitFor { synchronized(central.songs) { central.songs.any { it != null } } }
    }

    @Test
    fun tellsWhatWentWrong() {
        sync()
        waitFor { LyriconOutput.status.value.link == LyriconLink.NO_APP }
        output.stop()
        install("1.0.30-beta2")
        sync()
        waitFor { LyriconOutput.status.value.link == LyriconLink.NEEDS_CORE }
        output.stop()
        FakeCentral(context, accept = false).start()
        sync()
        waitFor { LyriconOutput.status.value.link.failed }
        assertEquals(LyriconLink.REJECTED, LyriconOutput.status.value.link)
    }
}
