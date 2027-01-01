package com.olbyine.music.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** 拉取远程文本（自定义源脚本、歌单 JSON）。 */
class LxHttp(private val context: Context) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun fetch(url: String): String = String(fetchBytes(url), Charsets.UTF_8)

    /**
     * GitHub 上的文件：先试填的链接，失败或 4 秒没下完就接着试 GitHub 原地址和其他加速站，谁先成功用谁。
     * 其他链接只试它自己。
     */
    suspend fun fetchBytes(url: String): ByteArray {
        val places = candidates(normalize(url))
        if (places.size == 1) return download(places.single())
        return coroutineScope {
            val results = Channel<Result<ByteArray>>(places.size)
            var started = 0
            var finished = 0
            var problem: Throwable? = null
            try {
                while (finished < places.size) {
                    if (started < places.size) {
                        val place = places[started++]
                        launch { results.send(runCatching { download(place).also(::requireNotPage) }) }
                    }
                    val result = if (started < places.size) {
                        withTimeoutOrNull(HEAD_START_MS) { results.receive() } ?: continue
                    } else {
                        results.receive()
                    }
                    finished++
                    result.onSuccess { return@coroutineScope it }.onFailure { if (problem == null) problem = it }
                }
                throw IllegalStateException("GitHub 原地址和各加速站都下载失败（${problem?.message ?: "网络错误"}）")
            } finally {
                coroutineContext.cancelChildren()
            }
        }
    }

    private suspend fun download(normalized: String): ByteArray = runInterruptible(Dispatchers.IO) {
        val request = Request.Builder()
            .url(normalized)
            .header("User-Agent", UA)
            .header("Accept", "*/*")
            .build()
        LocalNetwork.guard(request.url.host) { client.newCall(request).execute() }.use { response ->
            if (!response.isSuccessful) error("请求失败（HTTP ${response.code}）")
            val length = response.body?.contentLength() ?: -1L
            if (length > MAX_BYTES) error("内容过大（${length / 1024 / 1024} MB）")
            val bytes = response.body?.bytes() ?: error("响应为空")
            if (bytes.size > MAX_BYTES) error("内容过大（${bytes.size / 1024 / 1024} MB）")
            bytes
        }
    }

    private fun normalize(url: String): String {
        val trimmed = url.trim()
        require(trimmed.isNotEmpty()) { "请输入链接" }
        val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
        require(withScheme.startsWith("http://") || withScheme.startsWith("https://")) { "只支持 http/https 链接" }
        return withScheme
    }

    companion object {
        private const val HEAD_START_MS = 4_000L
        private val github = Regex("^https?://(?:[^/]+/(?:https?://)?)?((?:raw\\.githubusercontent\\.com|github\\.com)/.+)$")

        // 加速站：在后面接上 GitHub 原地址
        private val mirrors = listOf("https://gh-proxy.org/", "https://ghproxy.net/", "https://gh.llkk.cc/", "https://ghproxy.cn/")

        internal fun candidates(url: String): List<String> {
            val origin = github.find(url)?.let { "https://" + it.groupValues[1] } ?: return listOf(url)
            val host = url.substringAfter("://").substringBefore('/')
            return (listOf(url, origin) + mirrors.filterNot { it.contains("//$host/") }.map { it + origin }).distinct()
        }

        /** 加速站停用后常常照样回 200，内容却是个网页 */
        internal fun requireNotPage(bytes: ByteArray) {
            val head = String(bytes, 0, minOf(bytes.size, 600), Charsets.UTF_8).trimStart('\uFEFF', ' ', '\r', '\n', '\t')
            if (head.startsWith("<") && pageMark.containsMatchIn(head)) error("返回的是网页，不是文件")
        }

        private val pageMark = Regex("<!doctype html|<html", RegexOption.IGNORE_CASE)

        private const val MAX_BYTES = 9L * 1024 * 1024
        private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
    }
}
