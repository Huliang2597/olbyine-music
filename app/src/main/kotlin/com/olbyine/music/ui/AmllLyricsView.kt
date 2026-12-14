package com.olbyine.music.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.olbyine.music.data.LyricLine
import com.olbyine.music.data.LyricsDocument
import com.olbyine.music.data.mergeSimultaneousLines
import com.olbyine.music.playback.PlaybackState
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
internal fun AmllLyricsView(
    document: LyricsDocument,
    rawTtml: String?,
    playback: PlaybackState,
    fontSize: Float,
    lineGap: Float = 1.2f,
    fontWeight: Int,
    fontPath: String?,
    inactiveOpacity: Float,
    offsetMs: Long,
    onLineTap: (Long?) -> Unit,
    onTouching: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    fadeTopDp: Float = 0f,
    fadeBottomDp: Float = 0f,
    lineBlur: Boolean = false,
    playedOpacity: Float = .85f,
    wordByWord: Boolean = true,
    showTranslation: Boolean = true,
    showRoman: Boolean = true,
    subScale: Float = .5f,
    doubleTapSeek: Boolean = true,
    alignPosition: Float = .5f,
    onLongPress: ((Int?) -> Unit)? = null,
) {
    val latestLineTap = rememberUpdatedState(onLineTap)
    val latestTouching = rememberUpdatedState(onTouching)
    val latestLongPress = rememberUpdatedState(onLongPress)
    val host = remember {
        AmllViewHost(
            onLineTap = { latestLineTap.value(it) },
            onTouching = { latestTouching.value(it) },
        )
    }
    val documentJson = remember(document, rawTtml) { amllDocumentJson(document, rawTtml) }
    val foreground = MaterialTheme.colorScheme.onBackground
    val fontScale = LocalDensity.current.fontScale
    val reduceMotion = LocalReduceMotion.current
    val styleJson = remember(fontSize, fontScale, fontWeight, fontPath, inactiveOpacity, foreground, reduceMotion, lineBlur, showTranslation, showRoman, subScale, doubleTapSeek, alignPosition, lineGap, playedOpacity, wordByWord) {
        JSONObject()
            .put("alignPosition", alignPosition.coerceIn(.15f, .85f).toDouble())
            .put("reduceMotion", reduceMotion)
            .put("lineBlur", lineBlur)
            .put("playedOpacity", playedOpacity.coerceIn(.2f, 1.2f).toDouble())
            .put("wordByWord", wordByWord)
            .put("showTranslation", showTranslation)
            .put("showRoman", showRoman)
            .put("subScale", subScale.coerceIn(.3f, 1f).toDouble())
            .put("lineGap", lineGap.coerceIn(1f, 2.4f).toDouble())
            .put("tapSeek", if (doubleTapSeek) "double" else "single")
            .put("fontSize", (fontSize * fontScale).toDouble())
            .put("fontWeight", fontWeight.coerceIn(100, 900))
            .put("fontVersion", fontPath?.let { File(it).name }.orEmpty())
            .put("inactiveOpacity", inactiveOpacity.coerceIn(0f, 1f).toDouble())
            .put("blendMode", "normal")
            .put("foreground", String.format(
                Locale.US, "rgba(%d,%d,%d,%.3f)",
                (foreground.red * 255).roundToInt(),
                (foreground.green * 255).roundToInt(),
                (foreground.blue * 255).roundToInt(),
                foreground.alpha,
            ))
            .toString()
    }
    SideEffect {
        host.update(documentJson, styleJson, playback, offsetMs, fontPath)
        host.setVisible(active)
        host.setFades(fadeTopDp, fadeBottomDp)
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, host) {
        val observer = LifecycleEventObserver { _, _ ->
            host.setLifecycleResumed(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        }
        lifecycle.addObserver(observer)
        host.setLifecycleResumed(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(host, playback.isPlaying, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (playback.isPlaying) {
                delay(500L)
                host.synchronizeClock()
            }
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                val longPress = AmllLongPressWatcher(context) { x, y ->
                    evaluateJavascript(amllLineProbeScript(x, y)) { raw ->
                        latestLongPress.value?.invoke(amllLineIndexOfProbe(document.lines, raw, offsetMs))
                    }
                }
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    blockNetworkLoads = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportMultipleWindows(false)
                    setSupportZoom(false)
                    builtInZoomControls = false
                    displayZoomControls = false
                    textZoom = 100
                    cacheMode = WebSettings.LOAD_DEFAULT
                }
                webViewClient = AmllAssetClient(context, host)
                host.attach(this)
                addJavascriptInterface(AmllJavascriptBridge(host), "OlbyineAndroid")
                setOnTouchListener { view, event ->
                    return@setOnTouchListener when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            host.nativeTouching(true)
                            longPress.down(view, event.x, event.y)
                            false
                        }
                        MotionEvent.ACTION_MOVE -> {
                            longPress.move(view, event.x, event.y)
                            false
                        }
                        MotionEvent.ACTION_UP -> {
                            host.nativeTouching(false)
                            longPress.up(view)
                        }
                        MotionEvent.ACTION_CANCEL -> {
                            host.nativeTouching(false)
                            longPress.up(view)
                            false
                        }
                        else -> false
                    }
                }
                loadUrl(AMLL_PAGE_URL)
            }
        },
        onRelease = { view ->
            host.release(view)
            view.setOnTouchListener(null)
            view.removeJavascriptInterface("OlbyineAndroid")
            view.stopLoading()
            view.webViewClient = WebViewClient()
            view.removeAllViews()
            view.destroy()
        },
        update = { },
    )
}

private class AmllViewHost(
    private val onLineTap: (Long?) -> Unit,
    private val onTouching: (Boolean) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var view: WebView? = null
    private var ready = false
    private var active = true
    private var documentJson = "{}"
    private var styleJson = "{}"
    private var lastDocumentJson: String? = null
    private var lastStyleJson: String? = null
    private var playback = PlaybackState()
    private var offsetMs = 0L
    private var forceSeek = true
    private var nativeHeld = false
    private var scriptHeld = false
    private var reportedHeld = false
    @Volatile private var fontPath: String? = null

    fun attach(webView: WebView) {
        view = webView
        ready = false
        if (!active) webView.onPause()
    }

    fun update(document: String, style: String, state: PlaybackState, offset: Long, font: String?) {
        val now = SystemClock.elapsedRealtime()
        val clockChanged = state != playback || offset != offsetMs
        val discontinuity = state.currentMediaId != playback.currentMediaId ||
            state.pendingSeekMs != playback.pendingSeekMs || offset != offsetMs ||
            abs(state.estimatedPosition(now) - playback.estimatedPosition(now)) > 250L
        forceSeek = forceSeek || discontinuity || documentJson != document
        documentJson = document
        styleJson = style
        playback = state
        offsetMs = offset
        fontPath = font
        flush(clockChanged)
    }

    fun fontFile(directory: File): File? = fontPath?.let { path ->
        runCatching { File(path).canonicalFile.takeIf { it.parentFile == directory && it.isFile } }
            .getOrNull()
    }

    private var lifecycleResumed = true
    private var visible = true
    private var fadeTop = 0f
    private var fadeBottom = 0f
    private var lastMask: String? = null

    fun setLifecycleResumed(value: Boolean) {
        lifecycleResumed = value
        setActive(lifecycleResumed && visible)
    }

    fun setVisible(value: Boolean) {
        if (visible == value) return
        visible = value
        setActive(lifecycleResumed && visible)
    }

    fun setFades(top: Float, bottom: Float) {
        fadeTop = top
        fadeBottom = bottom
        flushMask()
    }

    private fun flushMask() {
        if (!ready) return
        val script = lyricMaskScript(fadeTop, fadeBottom)
        if (script == lastMask) return
        lastMask = script
        view?.evaluateJavascript(script, null)
    }

    private fun setActive(value: Boolean) {
        if (active == value) return
        active = value
        if (value) {
            view?.onResume()
            forceSeek = true
            flush()
        } else {
            nativeHeld = false
            scriptHeld = false
            publishTouching()
            sendClock()
            view?.onPause()
        }
    }

    fun pageStarted(url: String?) {
        ready = false
        lastDocumentJson = null
        lastStyleJson = null
        lastMask = null
        forceSeek = true
        if (url != AMLL_PAGE_URL) {
            view?.removeJavascriptInterface("OlbyineAndroid")
            view?.stopLoading()
        }
    }

    fun pageReady() = fromPage {
        ready = true
        flush()
    }

    fun seekTo(value: String) = fromPage {
        val milliseconds = value.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
            ?: return@fromPage
        if (milliseconds > Long.MAX_VALUE.toDouble()) return@fromPage
        onLineTap((milliseconds.toLong() - offsetMs).coerceAtLeast(0L))
    }

    fun tap() = fromPage { onLineTap(null) }

    fun scriptTouching(value: Boolean) = fromPage {
        scriptHeld = value
        publishTouching()
    }

    fun nativeTouching(value: Boolean) {
        nativeHeld = value
        publishTouching()
    }

    fun synchronizeClock() {
        if (active) sendClock()
    }

    fun release(webView: WebView) {
        if (view !== webView) return
        ready = false
        view = null
        nativeHeld = false
        scriptHeld = false
        publishTouching()
    }

    private fun fromPage(action: () -> Unit) {
        mainHandler.post {
            val current = view ?: return@post
            if (current.url == AMLL_PAGE_URL) action()
        }
    }

    private fun publishTouching() {
        val held = nativeHeld || scriptHeld
        if (held != reportedHeld) {
            reportedHeld = held
            onTouching(held)
        }
    }

    private fun flush(clockChanged: Boolean = true) {
        if (!ready) return
        flushMask()
        if (lastStyleJson != styleJson) {
            invoke("setStyle", styleJson)
            lastStyleJson = styleJson
        }
        if (lastDocumentJson != documentJson) {
            invoke("setDocument", documentJson)
            lastDocumentJson = documentJson
            forceSeek = true
        }
        if (clockChanged || forceSeek) sendClock()
    }

    private fun sendClock() {
        if (!ready) return
        invoke("setPlayback", JSONObject()
            .put("positionMs", (playback.estimatedPosition() + offsetMs).coerceAtLeast(0L))
            .put("isPlaying", active && playback.isPlaying)
            .put("playbackSpeed", playback.playbackSpeed.toDouble())
            .put("seek", forceSeek)
            .toString())
        forceSeek = false
    }


    private fun invoke(method: String, payload: String) {
        val safeJson = payload.replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
        view?.evaluateJavascript("window.OlbyineLyrics && window.OlbyineLyrics.$method($safeJson);", null)
    }
}

private class AmllJavascriptBridge(private val host: AmllViewHost) {
    @JavascriptInterface fun ready() = host.pageReady()
    @JavascriptInterface fun seekTo(positionMs: String) = host.seekTo(positionMs)
    @JavascriptInterface fun onTap() = host.tap()
    @JavascriptInterface fun touching(value: Boolean) = host.scriptTouching(value)
}

private class AmllAssetClient(context: Context, private val host: AmllViewHost) : WebViewClient() {
    private val assets = context.applicationContext.assets
    private val fontDirectory = File(context.applicationContext.filesDir, "fonts").canonicalFile

    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) = host.pageStarted(url)

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
        localAsset(request.url, request.method)

    private fun localAsset(uri: Uri, method: String): WebResourceResponse {
        val path = uri.path.orEmpty()
        if (method != "GET" || uri.scheme != "https" || uri.host != AMLL_ASSET_HOST ||
            uri.port !in listOf(-1, 443) || uri.userInfo != null ||
            !path.startsWith("/assets/amll/") || path.contains('\\') ||
            path.split('/').any { it == ".." || it == "." }
        ) return deniedResponse(403, "Forbidden")
        val assetPath = path.removePrefix("/assets/")
        if (assetPath == "amll/custom-font") {
            val font = host.fontFile(fontDirectory) ?: return deniedResponse(404, "Not Found")
            val type = when (font.extension.lowercase(Locale.ROOT)) {
                "ttf" -> "font/ttf"
                "otf" -> "font/otf"
                "ttc" -> "font/collection"
                "woff" -> "font/woff"
                "woff2" -> "font/woff2"
                else -> return deniedResponse(415, "Unsupported Media Type")
            }
            return try {
                WebResourceResponse(type, null, 200, "OK", mapOf("Cache-Control" to "no-store"), FileInputStream(font))
            } catch (_: Exception) {
                deniedResponse(404, "Not Found")
            }
        }
        val mime = when (assetPath.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
            "html" -> "text/html"
            "js", "mjs" -> "text/javascript"
            "css" -> "text/css"
            "json", "map" -> "application/json"
            "wasm" -> "application/wasm"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "woff" -> "font/woff"
            "woff2" -> "font/woff2"
            "ttf" -> "font/ttf"
            else -> "application/octet-stream"
        }
        return try {
            val cacheControl = if (AMLL_IMMUTABLE_ASSET.matches(assetPath)) {
                "public, max-age=31536000, immutable"
            } else {
                "no-cache"
            }
            WebResourceResponse(mime, if (mime.startsWith("text/") || mime == "application/json") "UTF-8" else null,
                200, "OK", mapOf(
                    "Cache-Control" to cacheControl,
                    "X-Content-Type-Options" to "nosniff",
                    "Content-Security-Policy" to "default-src 'self'; script-src 'self' 'wasm-unsafe-eval'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; font-src 'self' data:; connect-src 'self'; frame-src 'none'; object-src 'none'; base-uri 'none'; form-action 'none'",
                ), assets.open(assetPath))
        } catch (_: Exception) {
            deniedResponse(404, "Not Found")
        }
    }

    private fun deniedResponse(code: Int, reason: String) = WebResourceResponse(
        "text/plain", "UTF-8", code, reason, emptyMap(), ByteArrayInputStream(ByteArray(0)),
    )
}

private fun amllDocumentJson(document: LyricsDocument, rawTtml: String?): String {
    val lines = JSONArray()
    mergeSimultaneousLines(document.lines).forEach { line ->
        val words = JSONArray()
        line.words.forEach { word ->
            words.put(JSONObject().put("word", word.text).put("startTime", word.startMs).put("endTime", word.endMs))
        }
        if (line.words.isEmpty()) {
            words.put(JSONObject().put("word", line.text).put("startTime", line.startMs).put("endTime", line.endMs))
        }
        lines.put(JSONObject()
            .put("text", line.text)
            .put("startTime", line.startMs)
            .put("endTime", line.endMs)
            .put("words", words)
            .put("translatedLyric", line.translation.orEmpty())
            .put("romanLyric", line.romanization.orEmpty())
            .put("isBG", false)
            .put("isDuet", false))
    }
    return JSONObject()
        .put("isSynchronized", document.isSynchronized)
        .put("rawTtml", rawTtml?.takeIf(String::isNotBlank) ?: JSONObject.NULL)
        .put("lines", lines)
        .toString()
}

private fun lyricMaskScript(topDp: Float, bottomDp: Float): String {
    val gradient = "linear-gradient(to bottom,transparent 0,transparent calc(var(--olbyine-fade-top) * .45)," +
        "#000 var(--olbyine-fade-top),#000 calc(100% - var(--olbyine-fade-bottom) - 64px)," +
        "transparent calc(100% - var(--olbyine-fade-bottom)))"
    val css = "@property --olbyine-fade-top{syntax:\"<length>\";inherits:false;initial-value:0px}" +
        "@property --olbyine-fade-bottom{syntax:\"<length>\";inherits:false;initial-value:0px}" +
        "#lyrics{transition:--olbyine-fade-top 280ms cubic-bezier(.23,1,.32,1),--olbyine-fade-bottom 280ms cubic-bezier(.23,1,.32,1);" +
        "-webkit-mask-image:$gradient;mask-image:$gradient}"
    return "(function(){var h=document.getElementById('lyrics');if(!h)return;" +
        "if(!document.getElementById('olbyine-mask')){var s=document.createElement('style');s.id='olbyine-mask';" +
        "s.textContent=${JSONObject.quote(css)};document.head.appendChild(s);}" +
        "h.style.setProperty('--olbyine-fade-top','${String.format(Locale.US, "%.1f", topDp)}px');" +
        "h.style.setProperty('--olbyine-fade-bottom','${String.format(Locale.US, "%.1f", bottomDp)}px');})();"
}

private const val AMLL_ASSET_HOST ="appassets.androidplatform.net"
private const val AMLL_PAGE_URL = "https://$AMLL_ASSET_HOST/assets/amll/index.html"
private val AMLL_IMMUTABLE_ASSET = Regex("""amll/assets/.+-[A-Za-z0-9_-]{8}\.(?:js|css)""")
private fun amllLineProbeScript(x: Float, y: Float): String {
    val px = String.format(Locale.US, "%.1f", x)
    val py = String.format(Locale.US, "%.1f", y)
    return """(function(){try{var dpr=window.devicePixelRatio||1;var x=$px/dpr,y=$py/dpr;var host=document.getElementById('lyrics');if(!host)return null;var node=host,top=-1;for(var depth=0;depth<10;depth++){var found=null,index=-1;var kids=node.children;for(var i=0;i<kids.length;i++){var r=kids[i].getBoundingClientRect();if(r.height<=0)continue;if(y>=r.top&&y<=r.bottom){found=kids[i];index=i;break}}if(!found)break;if(node===host)top=index;node=found}var texts=[];var cur=node;for(var k=0;k<4&&cur&&cur!==host;k++){var t=(cur.textContent||'').replace(/\s+/g,' ').trim();if(t)texts.push(t);cur=cur.parentElement}var stamp=null;var s=node.querySelector?node.querySelector('[data-start-time]'):null;if(s&&s.dataset&&s.dataset.startTime!=null)stamp=String(s.dataset.startTime);return [stamp,texts,top]}catch(e){return null}})()"""
}

private fun amllLineIndexOfProbe(lines: List<LyricLine>, raw: String?, offsetMs: Long): Int? {
    val payload = raw?.trim()?.takeIf { it.isNotEmpty() && it != "null" } ?: return null
    val array = runCatching { org.json.JSONArray(payload) }.getOrNull() ?: return null
    val stamp = if (array.isNull(0)) null else array.optString(0).toDoubleOrNull()?.toLong()
    val texts = runCatching {
        val list = array.optJSONArray(1) ?: return@runCatching emptyList()
        (0 until list.length()).map { list.optString(it) }.filter { it.isNotBlank() }
    }.getOrDefault(emptyList())
    val top = if (array.length() > 2 && !array.isNull(2)) array.optInt(2, -1) else -1
    texts.forEach { text ->
        val exact = lines.indexOfFirst { it.text.trim() == text }
        if (exact >= 0) return exact
    }
    stamp?.let { time -> lineIndexAtTime(lines, time - offsetMs)?.let { return it } }
    if (top in lines.indices && texts.isNotEmpty()) {
        val candidate = lines[top].text.trim()
        if (candidate.isNotEmpty() && texts.any { it.contains(candidate) || candidate.contains(it) }) return top
    }
    texts.forEach { text ->
        amllLineIndexOf(lines, text)?.let { return it }
    }
    return null
}

private fun amllLineIndexOf(lines: List<LyricLine>, raw: String?): Int? {
    val text = raw?.trim()?.takeIf { it.isNotEmpty() && it != "null" } ?: return null
    lines.forEachIndexed { index, line ->
        val candidate = line.text.trim()
        if (candidate.isNotEmpty() && (candidate == text || text.startsWith(candidate))) return index
    }
    lines.forEachIndexed { index, line ->
        val candidate = line.text.trim()
        if (candidate.length >= 4 && text.contains(candidate)) return index
    }
    return null
}

private fun lineIndexAtTime(lines: List<LyricLine>, positionMs: Long): Int? {
    var best = -1
    lines.forEachIndexed { index, line -> if (line.startMs <= positionMs) best = index }
    return best.takeIf { it >= 0 }
}

private class AmllLongPressWatcher(context: Context, private val onFire: (Float, Float) -> Unit) {
    private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var downX = 0f
    private var downY = 0f
    private var fired = false
    private val runnable = Runnable {
        fired = true
        onFire(downX, downY)
    }

    fun down(view: View, x: Float, y: Float) {
        downX = x
        downY = y
        fired = false
        view.removeCallbacks(runnable)
        view.postDelayed(runnable, 430L)
    }

    fun move(view: View, x: Float, y: Float) {
        if (fired) return
        if (abs(x - downX) > slop || abs(y - downY) > slop) view.removeCallbacks(runnable)
    }

    fun up(view: View): Boolean {
        view.removeCallbacks(runnable)
        val consume = fired
        fired = false
        return consume
    }
}
