package com.olbyine.music.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 在隐藏的 WebView 里运行洛雪音乐的自定义源脚本（window.lx 契约）。
 * 只用于「取播放地址」，音源列表与歌曲元数据仍由内置的洛雪源提供。
 */
class LxScriptRunner(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        // 自己搭在家里的音源：安卓 17 要先有局域网权限
        .addInterceptor { chain -> LocalNetwork.guard(chain.request().url.host) { chain.proceed(chain.request()) } }
        .build()

    private var webView: WebView? = null
    private var loading: CompletableDeferred<Result<List<LxSourceInfo>>>? = null
    @Volatile private var runtimeError: String = ""
    private var pageReady: CompletableDeferred<Unit>? = null
    private var currentScriptId: String? = null
    private var sources: List<LxSourceInfo> = emptyList()
    private val calls = ConcurrentHashMap<String, CompletableDeferred<String>>()
    private val httpCalls = ConcurrentHashMap<String, okhttp3.Call>()
    private var sequence = 0
    private var generation = 0

    fun cachedSources(scriptId: String): List<LxSourceInfo>? =
        if (currentScriptId == scriptId && sources.isNotEmpty()) sources else null

    /** 各脚本最近一次取地址的结果，给设置页显示用 */
    data class LastCall(val ok: Boolean, val detail: String)

    private val _lastCalls = MutableStateFlow<Map<String, LastCall>>(emptyMap())
    val lastCalls: StateFlow<Map<String, LastCall>> = _lastCalls

    fun report(scriptId: String, ok: Boolean, detail: String) {
        _lastCalls.update { it + (scriptId to LastCall(ok, detail)) }
    }

    private val _notices = MutableStateFlow<Map<String, String>>(emptyMap())

    /** 脚本自己发出的更新提示（updateAlert） */
    val notices: StateFlow<Map<String, String>> = _notices

    // 整首歌全靠超时失败的脚本，多半是服务器停了：先歇一阵，免得每首歌都要干等
    private val resting = ConcurrentHashMap<String, Long>()

    fun rest(scriptId: String) {
        resting[scriptId] = android.os.SystemClock.elapsedRealtime() + REST_MS
    }

    fun isResting(scriptId: String): Boolean = (resting[scriptId] ?: 0L) > android.os.SystemClock.elapsedRealtime()

    // 预加载下一首和当前这首会同时来取，脚本只能初始化一次
    suspend fun prepare(script: LxScript, force: Boolean = false): List<LxSourceInfo> = prepareLock.withLock {
        if (force) {
            currentScriptId = null
            resting.remove(script.id)
        }
        boot(script)
    }

    private val prepareLock = Mutex()

    private suspend fun boot(script: LxScript): List<LxSourceInfo> = withContext(Dispatchers.Main) {
        if (currentScriptId == script.id && sources.isNotEmpty()) return@withContext sources
        val ready = CompletableDeferred<Result<List<LxSourceInfo>>>()
        loading = ready
        runtimeError = ""
        sources = emptyList()
        currentScriptId = script.id
        httpCalls.values.forEach { runCatching { it.cancel() } }
        httpCalls.clear()
        val view = webView ?: createWebView().also { webView = it }
        // 每个脚本都从干净的页面开始，上一个脚本留下的变量和定时器不会带过来
        pageReady = CompletableDeferred()
        view.loadDataWithBaseURL("https://lx.local/", "<html><body></body></html>", "text/html", "utf-8", null)
        withTimeoutOrNull(5_000L) { pageReady?.await() }
        view.evaluateJavascript("window.__lxBase=${(++generation % 2_000) * 1_000_000}", null)
        view.evaluateJavascript(asset("lx/runner.js"), null)
        view.evaluateJavascript("__lxBoot(" + JSONObject.quote(script.code) + ")", null)
        val result = withTimeoutOrNull(INIT_TIMEOUT_MS) { ready.await() }
        val list = result?.getOrNull()
        if (list.isNullOrEmpty()) {
            currentScriptId = null
            val reason = result?.exceptionOrNull()?.message
                ?: runtimeError.takeIf { it.isNotBlank() }
                ?: "脚本没有发送 inited 事件（可能不是洛雪格式的自定义源）"
            error(reason)
        }
        sources = list
        list
    }

    suspend fun musicUrl(script: LxScript, source: String, type: String, music: JSONObject): String {
        prepare(script)
        val callId = synchronized(calls) { "c${++sequence}" }
        val deferred = CompletableDeferred<String>()
        calls[callId] = deferred
        val payload = JSONObject.quote(music.toString())
        withContext(Dispatchers.Main) {
            webView?.evaluateJavascript(
                "__lxCallMusicUrl(" + JSONObject.quote(callId) + "," + JSONObject.quote(source) + "," +
                    JSONObject.quote(type) + "," + payload + ")",
                null,
            )
        }
        try {
            return withTimeoutOrNull(25_000L) { deferred.await() } ?: error("脚本取地址超时")
        } finally {
            calls.remove(callId)
        }
    }

    fun release() {
        main.post {
            runCatching {
                webView?.destroy()
            }
            webView = null
            currentScriptId = null
            sources = emptyList()
        }
        httpCalls.values.forEach { runCatching { it.cancel() } }
        httpCalls.clear()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(): WebView = WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.blockNetworkLoads = false
        addJavascriptInterface(Bridge(), "OlbyineLx")
        webViewClient = object : android.webkit.WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                pageReady?.complete(Unit)
            }

            // 系统回收了网页进程：不处理的话整个应用会跟着闪退
            override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                runCatching { view?.destroy() }
                webView = null
                currentScriptId = null
                sources = emptyList()
                calls.values.forEach { it.completeExceptionally(IllegalStateException("脚本运行环境被系统回收")) }
                return true
            }
        }
    }

    private fun asset(path: String): String =
        runCatching { context.assets.open(path).bufferedReader().use { it.readText() } }.getOrDefault("")

    private inner class Bridge {
        @JavascriptInterface
        fun ready() = Unit

        @JavascriptInterface
        fun inited(sourcesJson: String, message: String) {
            val parsed = parseSources(sourcesJson)
            val target = loading
            if (parsed.isEmpty()) {
                target?.complete(Result.failure(IllegalStateException(message.ifBlank { "脚本没有声明任何音源" })))
                return
            }
            target?.complete(Result.success(parsed))
        }

        @JavascriptInterface
        fun bootError(message: String) {
            runtimeError = message
            loading?.complete(Result.failure(IllegalStateException(message)))
        }

        @JavascriptInterface
        fun runtimeError(message: String) {
            if (runtimeError.isBlank()) runtimeError = message
        }

        @JavascriptInterface
        fun updateAlert(log: String, url: String) {
            val id = currentScriptId ?: return
            _notices.update { it + (id to listOf(log.trim(), url.trim()).filter(String::isNotBlank).joinToString("\n")) }
        }

        @JavascriptInterface
        fun timer(id: Int, delayMs: Int) {
            main.postDelayed({ runCatching { webView?.evaluateJavascript("window.__lxOnTimer&&__lxOnTimer($id)", null) } }, delayMs.toLong())
        }

        /** 不补位的 RSA 公钥加密，收发都是 Base64；出错返回空串 */
        @JavascriptInterface
        fun rsa(data: String, publicKey: String): String = runCatching {
            val key = publicKey.replace(Regex("-----[^-]+-----"), "").replace(Regex("\\s"), "")
            val spec = java.security.spec.X509EncodedKeySpec(android.util.Base64.decode(key, android.util.Base64.DEFAULT))
            val cipher = javax.crypto.Cipher.getInstance("RSA/ECB/NoPadding")
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, java.security.KeyFactory.getInstance("RSA").generatePublic(spec))
            android.util.Base64.encodeToString(cipher.doFinal(android.util.Base64.decode(data, android.util.Base64.DEFAULT)), android.util.Base64.NO_WRAP)
        }.getOrDefault("")

        @JavascriptInterface
        fun request(id: Int, url: String, optionsJson: String) {
            val options = runCatching { JSONObject(optionsJson) }.getOrNull() ?: JSONObject()
            val binary = options.optBoolean("binary")
            val call = runCatching { buildCall(url, options) }
                .getOrElse { error ->
                    evaluate("__lxOnHttpError($id, " + JSONObject.quote(error.message ?: "请求参数有误") + ")")
                    return
                }
            httpCalls[id.toString()] = call
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, error: java.io.IOException) {
                    httpCalls.remove(id.toString())
                    evaluate("__lxOnHttpError($id, " + JSONObject.quote(error.message ?: "网络请求失败") + ")")
                }

                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    httpCalls.remove(id.toString())
                    // 读正文时断线、超时也要告诉脚本，不然它会当成收到了空内容
                    runCatching {
                        response.use {
                            val text = if (binary) {
                                android.util.Base64.encodeToString(it.body?.bytes() ?: ByteArray(0), android.util.Base64.NO_WRAP)
                            } else {
                                it.body?.string().orEmpty()
                            }
                            val headers = JSONObject()
                            it.headers.names().forEach { name -> headers.put(name.lowercase(), it.headers.values(name).joinToString(", ")) }
                            "__lxOnHttp($id, ${it.code}, ${JSONObject.quote(it.message)}, ${JSONObject.quote(text)}, " +
                                "${JSONObject.quote(headers.toString())}, $binary)"
                        }
                    }.fold(
                        onSuccess = ::evaluate,
                        onFailure = { error -> evaluate("__lxOnHttpError($id, " + JSONObject.quote(error.message ?: "网络请求失败") + ")") },
                    )
                }
            })
        }

        @JavascriptInterface
        fun cancel(id: Int) {
            httpCalls.remove(id.toString())?.let { runCatching { it.cancel() } }
        }

        @JavascriptInterface
        fun resolve(callId: String, url: String) {
            calls[callId]?.complete(url)
        }

        @JavascriptInterface
        fun reject(callId: String, message: String) {
            calls.remove(callId)?.completeExceptionally(IllegalStateException(message))
        }
    }

    private fun buildCall(url: String, options: JSONObject): okhttp3.Call {
        val method = options.optString("method", "get").ifBlank { "get" }.uppercase(java.util.Locale.ROOT)
        val builder = Request.Builder().url(url).header("User-Agent", DEFAULT_UA).header("Accept", "application/json")
        var typed = false
        options.optJSONObject("headers")?.let { headers ->
            headers.keys().forEach { key ->
                runCatching { builder.header(key, headers.optString(key)) }
                if (key.equals("Content-Type", ignoreCase = true)) typed = true
            }
        }
        // 脚本自己写了 Content-Type 就原样发出去；请求体带类型的话 OkHttp 会把它盖掉
        fun body(text: String, type: okhttp3.MediaType) = text.toByteArray().toRequestBody(type.takeUnless { typed })
        val form = options.optJSONObject("form")
        val body = when {
            // GET / HEAD 不能带请求体，带了 OkHttp 会直接抛异常
            method == "GET" || method == "HEAD" -> null
            form != null -> body(
                form.keys().asSequence().joinToString("&") { key ->
                    java.net.URLEncoder.encode(key, "UTF-8") + "=" + java.net.URLEncoder.encode(form.optString(key), "UTF-8")
                },
                FORM,
            )
            options.has("body") && !options.isNull("body") -> body(options.optString("body"), JSON_MEDIA)
            else -> body("", JSON_MEDIA)
        }
        val call = client.newCall(builder.method(method, body).build())
        val timeoutMs = options.optLong("timeout", 0L).takeIf { it > 0L } ?: DEFAULT_TIMEOUT_MS
        call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
        return call
    }

    private fun evaluate(script: String) {
        main.post { runCatching { webView?.evaluateJavascript(script, null) } }
    }

    private fun parseSources(json: String): List<LxSourceInfo> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val list = ArrayList<LxSourceInfo>()
        root.keys().forEach { key ->
            val row = root.optJSONObject(key) ?: return@forEach
            val qualitys = row.optJSONArray("qualitys")?.let { array ->
                (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
            }.orEmpty()
            list += LxSourceInfo(key = key, name = row.optString("name").ifBlank { key }, qualitys = qualitys)
        }
        return list
    }

    companion object {
        private const val INIT_TIMEOUT_MS = 20_000L
        private const val DEFAULT_UA = "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/69.0.3497.100 Safari/537.36"
        private const val DEFAULT_TIMEOUT_MS = 13_000L
        private const val REST_MS = 180_000L
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val FORM = "application/x-www-form-urlencoded; charset=utf-8".toMediaType()
    }
}
