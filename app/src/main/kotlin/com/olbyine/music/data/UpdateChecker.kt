package com.olbyine.music.data

import com.olbyine.music.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class AppUpdate(
    val version: String,
    val notes: String,
    val pageUrl: String,
    val apkUrl: String?,
)

class UpdateChecker(client: OkHttpClient = OkHttpClient()) {
    private val client = client.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        // 连不上时 OkHttp 会挨个地址重试，不限总时长能卡上一两分钟
        .callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    /** 没有新版本返回 null；查不到就抛出原因，不能当成「已是最新」 */
    suspend fun check(current: String = BuildConfig.VERSION_NAME): AppUpdate? = withContext(Dispatchers.IO) {
        val latest = runCatching { fromApi() }.getOrElse { apiError ->
            // 接口按出口 IP 限次数，运营商共用 IP 时常常已经用完；网页地址不限次数，至少能拿到版本号
            runCatching { fromReleasePage() }.getOrElse { throw IOException(reason(apiError), apiError) }
        }
        latest.takeIf { isNewer(it.version, current) }
    }

    private class StatusException(val code: Int) : IOException("HTTP $code")

    private fun reason(error: Throwable): String = when {
        error is StatusException && (error.code == 403 || error.code == 429) -> "GitHub 限制了这个网络的查询次数，过一会儿再试"
        error is StatusException -> "GitHub 返回错误 ${error.code}"
        error is IOException -> "连不上 GitHub，检查网络或代理后再试"
        else -> "GitHub 返回的内容无法识别"
    }

    private fun fromApi(): AppUpdate {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$REPO/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Olbyine/${BuildConfig.VERSION_NAME}")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw StatusException(response.code)
            val json = JSONObject(response.body?.string().orEmpty())
            var apk: String? = null
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (index in 0 until assets.length()) {
                    val item = assets.optJSONObject(index) ?: continue
                    if (item.optString("name").endsWith(".apk", ignoreCase = true)) {
                        apk = item.optString("browser_download_url").takeIf(String::isNotBlank)
                        break
                    }
                }
            }
            return AppUpdate(
                version = versionOf(json.optString("tag_name")),
                notes = json.optString("body").trim(),
                pageUrl = json.optString("html_url").ifBlank { "https://github.com/$REPO/releases" },
                apkUrl = apk,
            )
        }
    }

    /** releases/latest 会跳转到 releases/tag/v1.5.1，从跳转地址里取版本号 */
    private fun fromReleasePage(): AppUpdate {
        val request = Request.Builder()
            .url("https://github.com/$REPO/releases/latest")
            .header("User-Agent", "Olbyine/${BuildConfig.VERSION_NAME}")
            .build()
        client.newCall(request).execute().use { response ->
            val target = response.header("Location").orEmpty()
            if (!response.isRedirect || "/releases/tag/" !in target) throw StatusException(response.code)
            return AppUpdate(versionOf(target.substringAfter("/releases/tag/").substringBefore('?')), "", target, null)
        }
    }

    private fun versionOf(tag: String): String = tag.removePrefix("v").removePrefix("V").trim()
        .also { check(it.firstOrNull()?.isDigit() == true) { "无法识别的版本号" } }

    companion object {
        const val REPO = "Huliang2597/olbyine-music"

        fun isNewer(candidate: String, current: String): Boolean {
            val left = parts(candidate)
            val right = parts(current)
            for (index in 0 until maxOf(left.size, right.size)) {
                val a = left.getOrElse(index) { 0 }
                val b = right.getOrElse(index) { 0 }
                if (a != b) return a > b
            }
            return false
        }

        private fun parts(version: String): List<Int> =
            version.split('.', '-', '+', '_', ' ')
                .map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
                .dropLastWhile { it == 0 }
    }
}
