package com.olbyine.music.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * 安卓 17 起，连局域网里的电视、NAS、音乐服务器要用户单独允许（「附近的设备」权限），没允许时一律连不上。
 * 所有会访问局域网的地方都先经过这里：真要连局域网地址、又没有权限时，才请用户允许一次。
 */
object LocalNetwork {
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
    private const val ANSWER_TIMEOUT_MS = 120_000L

    private var app: Context? = null
    @Volatile private var granted = false
    /** 这次打开软件期间已经说过「暂不」，别再反复弹 */
    @Volatile private var declined = false
    /** 已经确认在局域网里的主机。只记「是」：同一个域名在家和在外面解析出的地址可能不同 */
    private val known: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val _request = MutableStateFlow<CompletableDeferred<Boolean>?>(null)

    /** 不为空时，界面要弹出说明并请求权限 */
    val request: StateFlow<CompletableDeferred<Boolean>?> = _request

    /** 有几个能弹说明的界面正开着；都不在时不等，直接当没允许 */
    private val hosts = java.util.concurrent.atomic.AtomicInteger(0)

    fun attach(context: Context) { app = context.applicationContext }
    fun hostShown() { hosts.incrementAndGet() }
    fun hostHidden() { hosts.decrementAndGet() }

    fun allowed(): Boolean {
        if (Build.VERSION.SDK_INT < 37 || granted) return true
        val context = app ?: return true
        if (context.applicationInfo.targetSdkVersion < 37) return true
        return (context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED).also { granted = it }
    }

    fun answer(ok: Boolean, remember: Boolean = true) {
        if (ok) granted = true else if (remember) declined = true
        val pending = _request.value ?: return
        _request.value = null
        pending.complete(ok)
    }

    /** 请用户允许；[again]：用户自己点了投屏、连接这类按钮，之前说过「暂不」也再问一次 */
    suspend fun ask(again: Boolean = false): Boolean {
        if (allowed()) return true
        if (hosts.get() <= 0 || declined && !again) return false
        val pending = synchronized(this) { _request.value ?: CompletableDeferred<Boolean>().also { _request.value = it } }
        return withTimeoutOrNull(ANSWER_TIMEOUT_MS) { pending.await() } ?: allowed().also { answer(it, remember = false) }
    }

    /** 地址在局域网里才会问；公网地址什么都不做 */
    suspend fun ensure(address: String, again: Boolean = false): Boolean {
        if (allowed()) return true
        if (!withContext(Dispatchers.IO) { isLocal(address) }) return true
        return ask(again)
    }

    /** 给后台线程里的网络请求用，不能在主线程调 */
    fun awaitFor(address: String) {
        if (allowed() || !isLocal(address)) return
        if (declined || hosts.get() <= 0) return
        try { runBlocking { ask() } } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
    }

    /** 没有权限时系统只会报超时，换成看得懂的原因 */
    fun explain(address: String, error: IOException): IOException =
        if (allowed() || !isLocal(address)) error else IOException(DENIED, error)

    fun <T> guard(address: String, block: () -> T): T {
        if (allowed()) return block()
        awaitFor(address)
        return try { block() } catch (error: IOException) { throw explain(address, error) }
    }

    const val DENIED = "没有「附近的设备」权限，连不上局域网里的设备。请到系统的应用信息 → 权限里允许后再试"

    /** [address] 可以是完整网址，也可以只是主机名或 IP。会查 DNS，别在主线程调 */
    fun isLocal(address: String): Boolean {
        val host = hostOf(address) ?: return false
        val name = host.lowercase().trimEnd('.')
        if (name in known) return true
        val local = when {
            name == "localhost" -> false
            LOCAL_SUFFIXES.any(name::endsWith) -> true
            else -> runCatching { InetAddress.getAllByName(name).any(::isPrivate) }.getOrDefault('.' !in name)
        }
        if (local) known.add(name)
        return local
    }

    private val LOCAL_SUFFIXES = listOf(".local", ".lan", ".home.arpa")

    private fun hostOf(address: String): String? {
        val text = address.trim()
        val host = if ("://" in text) runCatching { URI(text.substringBefore('?').replace(" ", "%20")).host }.getOrNull() ?: text.substringAfter("://").substringBefore('/').substringAfterLast('@').let(::withoutPort)
        else withoutPort(text)
        return host.trim('[', ']').substringBefore('%').takeIf { it.isNotBlank() }
    }

    private fun withoutPort(text: String): String = when {
        text.startsWith("[") -> text.substringBefore(']')
        text.count { it == ':' } == 1 -> text.substringBefore(':')
        else -> text
    }

    private fun isPrivate(address: InetAddress): Boolean {
        if (address.isLoopbackAddress) return false
        if (address.isSiteLocalAddress || address.isLinkLocalAddress || address.isMulticastAddress) return true
        val bytes = address.address
        return if (address is Inet6Address) (bytes[0].toInt() and 0xFE) == 0xFC
        // 运营商级内网 100.64.0.0/10 也算在内
        else (bytes[0].toInt() and 0xFF) == 100 && (bytes[1].toInt() and 0xC0) == 64
    }
}
