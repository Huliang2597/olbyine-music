package com.olbyine.music.ui.headphone

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONTokener
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** 一条搜图结果：原图地址 + 缩略图地址（缩略图走必应自己的 CDN，几乎总能打开）。 */
data class ImageHit(val full: String, val thumb: String, val transparent: Boolean)

/**
 * 自动搜图。各家图片搜索都会拦截直接抓取，所以在手机上开一个看不见的 WebView，
 * 像真人浏览器一样打开必应图片（cn.bing.com，国内外都能用），等页面脚本把结果
 * 渲染出来后读取每张图的原图地址。先搜“透明背景”的产品图（抠好图的渲染图做立体效果最好），
 * 再搜普通结果补足。
 */
object ImageSearch {
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).followRedirects(true).build()
    }

    private const val JS = """(function(){var r=[];
document.querySelectorAll('a.iusc,a[m]').forEach(function(a){try{var m=JSON.parse(a.getAttribute('m'));if(m&&m.murl)r.push([m.murl,m.turl||m.murl]);}catch(e){}});
return JSON.stringify(r.slice(0,40));})()"""

    suspend fun search(context: Context, query: String): List<ImageHit> {
        val q = Uri.encode(query)
        val transparent = scrape(context, "https://cn.bing.com/images/search?q=$q&qft=+filterui:photo-transparent&form=IRFLTR&first=1")
            .map { ImageHit(it.first, it.second, true) }
        val normal = scrape(context, "https://cn.bing.com/images/search?q=$q&form=HDRSC2&first=1")
            .map { ImageHit(it.first, it.second, false) }
        return (transparent + normal).distinctBy { it.full }.take(40)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun scrape(context: Context, url: String): List<Pair<String, String>> = withContext(Dispatchers.Main) {
        withTimeoutOrNull(16_000L) {
            suspendCancellableCoroutine { cont ->
                val handler = Handler(Looper.getMainLooper())
                val web = WebView(context.applicationContext)
                var done = false
                var tries = 0
                fun finish(result: List<Pair<String, String>>) {
                    if (done) return
                    done = true
                    handler.removeCallbacksAndMessages(null)
                    if (cont.isActive) cont.resume(result)
                    handler.post { runCatching { web.stopLoading(); web.destroy() } }
                }
                lateinit var poll: Runnable
                poll = Runnable {
                    if (done) return@Runnable
                    web.evaluateJavascript(JS) { raw ->
                        val hits = parse(raw)
                        if (hits.size >= 16 || ++tries >= 18) {
                            finish(hits)
                        } else {
                            web.evaluateJavascript("window.scrollBy(0,2400)", null)
                            handler.postDelayed(poll, 450L)
                        }
                    }
                }
                web.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    userAgentString = UA
                    blockNetworkImage = true
                    loadsImagesAutomatically = false
                }
                web.layout(0, 0, 1280, 2400)
                web.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        handler.removeCallbacks(poll)
                        handler.postDelayed(poll, 500L)
                    }
                }
                cont.invokeOnCancellation { handler.post { if (!done) { done = true; runCatching { web.destroy() } } } }
                web.loadUrl(url, mapOf("Accept-Language" to "zh-CN,zh;q=0.9,en;q=0.8"))
            }
        } ?: emptyList()
    }

    private fun parse(raw: String?): List<Pair<String, String>> = runCatching {
        val text = JSONTokener(raw ?: return emptyList()).nextValue() as? String ?: return emptyList()
        val array = JSONArray(text)
        (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONArray(i) ?: return@mapNotNull null
            val full = item.optString(0)
            if (!full.startsWith("http")) null else full to item.optString(1).ifBlank { full }
        }
    }.getOrDefault(emptyList())

    /** 下载并解码，最长边不超过 maxSide。 */
    suspend fun fetch(url: String, maxSide: Int): Bitmap? = withContext(Dispatchers.IO) {
        val bytes = runCatching {
            client.newCall(
                Request.Builder().url(url).header("User-Agent", UA).header("Referer", "https://cn.bing.com/").build(),
            ).execute().use { if (it.isSuccessful) it.body?.bytes() else null }
        }.getOrNull() ?: return@withContext null
        decode(bytes, maxSide)
    }

    fun decode(bytes: ByteArray, maxSide: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxSide || bounds.outHeight / (sample * 2) >= maxSide) sample *= 2
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val scale = maxSide.toFloat() / maxOf(raw.width, raw.height)
        if (scale < 1f) Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt().coerceAtLeast(1), (raw.height * scale).toInt().coerceAtLeast(1), true) else raw
    }.getOrNull()
}
