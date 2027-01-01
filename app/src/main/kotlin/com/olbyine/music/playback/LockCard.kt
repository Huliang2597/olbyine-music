package com.olbyine.music.playback

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.session.MediaSession
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import com.olbyine.music.playback.usb.UsbAudioDriver
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 免 Root 的锁屏歌词。ColorOS 按包名查名单，名单只有系统签名的应用能改，连 Shizuku（shell 身份）都会被拒绝，
 * 所以由单独安装的「锁屏歌词助手」（工程里的 :lockcard）借用名单里的包名，把这边的播放会话转给系统。
 * Olbyine 自己的包名不动，登录和歌曲都不受影响。
 *
 * 消息编号和字段名要和 :lockcard 的 LockCardService 保持一致。
 */
internal object LockCard {
    class Name(val packageName: String, val title: String)

    /** 助手能借用的包名，都在系统名单里并且开着歌词入口 */
    val names = listOf(
        Name("com.kugou.android", "酷狗音乐"),
        Name("com.tencent.qqmusic", "QQ 音乐"),
        Name("com.netease.cloudmusic", "网易云音乐"),
    )

    enum class State { IDLE, CONNECTING, BLOCKED, NO_NOTIFICATIONS, SHOWING }

    val state = MutableStateFlow(State.IDLE)

    /** 播放服务在跑时，让它马上再连一次。设置页用 */
    @Volatile var retry: (() -> Unit)? = null

    private const val SERVICE = "com.olbyine.lockcard.LockCardService"
    private const val SETUP = "com.olbyine.lockcard.SetupActivity"

    /** 装着的助手。同名的正版播放器签名不同，不会被当成助手 */
    fun helper(context: Context): Name? = names.firstOrNull { isHelper(context, it.packageName) }

    /** 已经被正版播放器占用的名字，装不了同名的助手 */
    fun taken(context: Context): List<Name> = names.filter { installed(context, it.packageName) && !isHelper(context, it.packageName) }

    fun service(name: Name) = Intent().setComponent(ComponentName(name.packageName, SERVICE))

    fun setup(name: Name): Intent = Intent().setComponent(ComponentName(name.packageName, SETUP)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun installed(context: Context, name: String): Boolean =
        runCatching { context.packageManager.getPackageInfo(name, 0) }.isSuccess

    fun isHelper(context: Context, name: String): Boolean = names.any { it.packageName == name } && runCatching {
        context.packageManager.checkSignatures(context.packageName, name) == PackageManager.SIGNATURE_MATCH &&
            context.packageManager.getServiceInfo(ComponentName(name, SERVICE), 0).exported
    }.getOrDefault(false)
}

/** 播放服务和助手之间的连接。都在主线程上用。 */
internal class LockCardLink(
    private val context: Context,
    private val token: MediaSession.Token,
    private val open: () -> PendingIntent,
    private val favorite: () -> Boolean,
    private val setFavorite: (Boolean) -> Unit,
    private val onChanged: () -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val inbox = Messenger(Handler(Looper.getMainLooper()) { receive(it); true })
    private var enabled = false
    private var bound: LockCard.Name? = null
    private var outbox: Messenger? = null
    private var sentFavorite: Boolean? = null
    private var sentSilence: Boolean? = null

    init {
        LockCard.retry = { handler.post(::onPlaying) }
    }

    /** 助手的卡片已经在系统里了，这边的媒体通知要让开，不然会有两张 */
    val showing: Boolean get() = LockCard.state.value == LockCard.State.SHOWING

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            handler.removeCallbacks(blocked)
            outbox = Messenger(service ?: return)
            show()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            outbox = null
            change(LockCard.State.CONNECTING)
        }

        /** 助手更新或被卸载，原来的连接不会再恢复 */
        override fun onBindingDied(name: ComponentName?) {
            disconnect()
            handler.postDelayed(::connect, RETRY_MS)
        }

        override fun onNullBinding(name: ComponentName?) = blocked.run()
    }

    /** 系统没让助手启动（ColorOS 默认拦截应用互相拉起） */
    private val blocked = Runnable {
        if (bound != null && outbox == null) {
            disconnect()
            change(LockCard.State.BLOCKED)
        }
    }

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = refreshSilence()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = refreshSilence()
    }

    fun setEnabled(value: Boolean, playing: Boolean) {
        enabled = value
        if (!value) disconnect() else if (playing) connect()
    }

    /** 开始播放、换歌时调用：没连上就去连，缺通知权限的再问一次。没装助手时很快返回 */
    fun onPlaying() {
        if (!enabled) return
        if (bound == null) connect() else if (outbox != null && LockCard.state.value == LockCard.State.NO_NOTIFICATIONS) show()
    }

    fun refreshFavorite() {
        val value = favorite()
        if (outbox == null || value == sentFavorite) return
        sentFavorite = value
        send(Message.obtain(null, FAVORITE, if (value) 1 else 0, 0))
    }

    fun close() {
        enabled = false
        LockCard.retry = null
        disconnect()
    }

    private fun connect() {
        if (!enabled || bound != null) return
        val name = LockCard.helper(context) ?: return change(LockCard.State.IDLE)
        bound = name
        change(LockCard.State.CONNECTING)
        val accepted = runCatching {
            context.bindService(LockCard.service(name), connection, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)
        }.getOrDefault(false)
        audio.registerAudioDeviceCallback(devices, handler)
        if (accepted) handler.postDelayed(blocked, BLOCKED_AFTER_MS) else blocked.run()
    }

    private fun disconnect() {
        handler.removeCallbacks(blocked)
        if (bound != null) {
            audio.unregisterAudioDeviceCallback(devices)
            runCatching { context.unbindService(connection) }
        }
        bound = null
        outbox = null
        sentFavorite = null
        sentSilence = null
        change(LockCard.State.IDLE)
    }

    private fun show() {
        val name = bound ?: return
        val liked = favorite()
        val silence = silenceAllowed()
        sentFavorite = liked
        sentSilence = silence
        send(Message.obtain(null, SHOW).apply {
            replyTo = inbox
            data = Bundle().apply {
                putParcelable(KEY_TOKEN, token)
                putParcelable(KEY_OPEN, open())
                putBoolean(KEY_FAVORITE, liked)
                putBoolean(KEY_SILENCE, silence)
            }
        })
        // 让助手转到前台，不然它的静音音轨会被系统停掉。Olbyine 在后台时系统可能不允许，卡片照样能发
        runCatching { context.startForegroundService(LockCard.service(name)) }
    }

    /** 接着 USB 解码器时不让助手放静音音轨：多一条音轨会破坏原样输出 */
    private fun silenceAllowed(): Boolean = !UsbAudioDriver.enabled && audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).none {
        it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
    }

    private fun refreshSilence() {
        val value = silenceAllowed()
        if (outbox == null || value == sentSilence) return
        sentSilence = value
        send(Message.obtain(null, SILENCE, if (value) 1 else 0, 0))
    }

    private fun receive(message: Message) {
        if (outbox == null) return
        when (message.what) {
            REPLY_SHOWN -> change(if (message.arg1 == 1) LockCard.State.SHOWING else LockCard.State.NO_NOTIFICATIONS)
            REPLY_FAVORITE -> {
                setFavorite(message.arg1 == 1)
                // 收藏要联网，结果晚一点才知道。过一会儿把真实状态再发一次，没收藏成功时系统卡片上的爱心会改回来
                handler.postDelayed({ sentFavorite = null; refreshFavorite() }, FAVORITE_SETTLED_MS)
            }
        }
    }

    private fun send(message: Message) {
        runCatching { outbox?.send(message) }
    }

    private fun change(value: LockCard.State) {
        if (LockCard.state.value == value) return
        LockCard.state.value = value
        onChanged()
    }

    private companion object {
        const val SHOW = 1
        const val FAVORITE = 2
        const val SILENCE = 3
        const val REPLY_SHOWN = 1
        const val REPLY_FAVORITE = 2
        const val KEY_TOKEN = "token"
        const val KEY_OPEN = "open"
        const val KEY_FAVORITE = "favorite"
        const val KEY_SILENCE = "silence"

        const val BLOCKED_AFTER_MS = 6_000L
        const val RETRY_MS = 2_000L
        const val FAVORITE_SETTLED_MS = 3_000L
    }
}
