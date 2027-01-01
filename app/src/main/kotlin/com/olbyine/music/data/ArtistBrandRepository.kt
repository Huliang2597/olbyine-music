package com.olbyine.music.data

import android.content.Context
import android.graphics.BitmapFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 艺人主页 / 歌手信息页的品牌素材：本地缓存好的透明底 logo 文件（保留原色）、
 * Apple Music 的艺人照（有才有）和页面底色。
 */
data class ArtistBrand(
    val logoPath: String?,
    val background: Int?,
    val artworkUrl: String?,
    /** Apple Music 上核对成功（作品对得上）。 */
    val appleMatched: Boolean = false,
    /** 这次用了多少条作品名去核对；之后拿到更多作品名时，没核对上的可以再试一次。 */
    val checkedTitles: Int = 0,
)

/**
 * 艺人 logo 与艺人照：先找 Apple Music（艺人资料里的 musicContentColorLogoTrimmed 和 artwork），
 * 没有 logo 再找 TheAudioDB（strArtistLogo，只收真正透明底的图）。都按名字完全一致才用。
 *
 * 按“主名字”记（不随别名多少变化），结果在磁盘上记 7 天；请求失败（没网、令牌失效）的结果只放内存、
 * 不落盘，下次进来会重新找，不会把一次失败当成“这个艺人没有 logo”记一周。
 */
class ArtistBrandRepository(context: Context, private val apple: AppleMusicClient) {
    private val dir = File(context.cacheDir, "artist-brand").apply { mkdirs() }
    private val memory = ConcurrentHashMap<String, ArtistBrand>()
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    /** 内存里已有的结果（界面首帧用，不碰磁盘）。 */
    fun cached(primary: String): ArtistBrand? = memory[key(primary)]

    /** 内存或磁盘里已有的结果（不发请求）；要读磁盘，放在后台线程调。 */
    suspend fun stored(primary: String): ArtistBrand? = withContext(Dispatchers.IO) {
        val k = key(primary)
        memory[k] ?: readIndex(k)?.also { memory[k] = it }
    }

    /**
     * [titles]：网易云上这位艺人的歌名 / 专辑名，用来在 Apple Music 上确认是同一个人（同名艺人很多）。
     */
    suspend fun brand(primary: String, aliases: List<String> = emptyList(), titles: List<String> = emptyList()): ArtistBrand = withContext(Dispatchers.IO) {
        val k = key(primary)
        val wanted = titles.map(String::trim).filter(String::isNotEmpty).distinct()
        fun good(it: ArtistBrand) = (it.appleMatched || it.checkedTitles >= wanted.size) &&
            (it.logoPath == null || File(it.logoPath).exists()) // 图可能已被缓存清理删掉，要重新取
        memory[k]?.takeIf(::good)?.let { return@withContext it }
        locks.getOrPut(k) { Mutex() }.withLock {
            memory[k]?.takeIf(::good)?.let { return@withLock it }
            readIndex(k)?.takeIf(::good)?.let { memory[k] = it; return@withLock it }
            val names = (listOf(primary) + aliases).map(String::trim).filter(String::isNotEmpty).distinct()
            val (result, complete) = fetch(k, names, wanted)
            if (complete) writeIndex(k, result)
            memory[k] = result
            result
        }
    }

    /** 第二个值：这次的结论可不可靠（各处都有回应），可靠才落盘。 */
    private suspend fun fetch(k: String, names: List<String>, titles: List<String>): Pair<ArtistBrand, Boolean> {
        if (names.isEmpty()) return ArtistBrand(null, null, null) to true
        var complete = true
        val am = try {
            apple.artistBrand(names, titles)
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            complete = false
            null
        }
        val background = am?.background?.let { runCatching { 0xFF000000.toInt() or it.toInt(16) }.getOrNull() }
        val artwork = am?.artworkTemplate?.let { template ->
            template.replace("{w}", "1600").replace("{h}", "1600").replace("{c}", "bb").replace("{f}", "jpg")
        }
        am?.logoTemplate?.let { template ->
            val w = 1200
            val h = if (am.logoWidth > 0 && am.logoHeight > 0) (w.toLong() * am.logoHeight / am.logoWidth).toInt().coerceIn(40, 1200) else 420
            val url = template.replace("{w}", w.toString()).replace("{h}", h.toString())
                .replace("{c}", "bb").replace("{f}", "png")
                .replace(Regex("\\.(jpg|jpeg|webp)$"), ".png")
            when (val saved = saveLogo(k, url, requireAlpha = false)) {
                null -> complete = false
                else -> return ArtistBrand(saved, background, artwork, appleMatched = true, checkedTitles = titles.size) to complete
            }
        }
        for (name in names) {
            val url = "https://www.theaudiodb.com/api/v1/json/123/search.php".toHttpUrl().newBuilder()
                .addQueryParameter("s", name).build().toString()
            val body = try {
                text(url)
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                complete = false
                continue
            }
            val artist = runCatching { JSONObject(body) }.getOrNull()?.optJSONArray("artists")?.optJSONObject(0) ?: continue
            if (AppleMusicClient.brandKey(artist.optString("strArtist")) != AppleMusicClient.brandKey(name)) continue
            val logo = artist.optString("strArtistLogo").takeIf { it.startsWith("http") } ?: continue
            saveLogo(k, logo, requireAlpha = true)?.let { return ArtistBrand(it, background, artwork, am != null, titles.size) to complete }
        }
        return ArtistBrand(null, background, artwork, am != null, titles.size) to complete
    }

    /** 下载 logo；requireAlpha 时检查确实是透明底（四周大部分透明），不然在头图上会是一块方牌子。 */
    private fun saveLogo(k: String, url: String, requireAlpha: Boolean): String? = runCatching {
        val bytes = bytes(url)
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        try {
            if (!bitmap.hasAlpha()) return null
            if (requireAlpha) {
                var clear = 0
                var total = 0
                val w = bitmap.width
                val h = bitmap.height
                for (i in 0 until 40) {
                    val t = i / 39f
                    for ((x, y) in listOf((t * (w - 1)).toInt() to 0, (t * (w - 1)).toInt() to h - 1, 0 to (t * (h - 1)).toInt(), w - 1 to (t * (h - 1)).toInt())) {
                        total++
                        if ((bitmap.getPixel(x, y) ushr 24) < 24) clear++
                    }
                }
                if (clear < total * .8f) return null
            }
        } finally {
            bitmap.recycle()
        }
        val file = File(dir, "$k.png")
        dir.mkdirs()
        val temp = File(dir, "$k.png.tmp")
        temp.writeBytes(bytes)
        if (!temp.renameTo(file)) { file.delete(); temp.renameTo(file) }
        CacheLimit.wrote(bytes.size.toLong())
        file.absolutePath
    }.getOrNull()

    private fun readIndex(k: String): ArtistBrand? = runCatching {
        val file = File(dir, "$k.json")
        if (!file.exists() || System.currentTimeMillis() - file.lastModified() > TTL) return null
        val row = JSONObject(file.readText())
        val logo = row.optString("logo").takeIf { it.isNotEmpty() && File(it).exists() }
        if (row.optString("logo").isNotEmpty() && logo == null) return null
        ArtistBrand(
            logo,
            row.optLong("bg").takeIf { row.has("bg") }?.toInt(),
            row.optString("art").takeIf(String::isNotEmpty),
            row.optBoolean("am"),
            row.optInt("titles"),
        )
    }.getOrNull()

    private fun writeIndex(k: String, brand: ArtistBrand) {
        runCatching {
            val row = JSONObject().put("logo", brand.logoPath.orEmpty()).put("art", brand.artworkUrl.orEmpty())
                .put("am", brand.appleMatched).put("titles", brand.checkedTitles)
            brand.background?.let { row.put("bg", it.toLong() and 0xFFFFFFFFL) }
            dir.mkdirs()
            File(dir, "$k.json").writeText(row.toString())
        }
    }

    private fun text(url: String): String = String(bytes(url))

    private fun bytes(url: String): ByteArray {
        val request = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android 14)").build()
        http.newCall(request).execute().use { response ->
            require(response.isSuccessful) { "HTTP ${response.code}" }
            return response.body?.bytes() ?: ByteArray(0)
        }
    }

    private fun key(primary: String): String {
        val name = AppleMusicClient.brandKey(primary).ifEmpty { primary.trim() }
        return "v3-" + MessageDigest.getInstance("SHA-1").digest(name.toByteArray()).joinToString("") { "%02x".format(it) }.take(20)
    }

    private companion object {
        const val TTL = 7L * 24 * 3600 * 1000
    }
}
