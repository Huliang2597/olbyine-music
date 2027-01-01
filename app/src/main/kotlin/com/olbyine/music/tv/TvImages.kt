package com.olbyine.music.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** 封面来源：一个地址（网络、文件、content://），或者本地曲目（可能要从音频文件里取内嵌封面）。 */
sealed interface TvArt {
    data class Url(val url: String?) : TvArt
    data class Local(val track: Track) : TvArt
    data object None : TvArt
}

internal fun TvArt.source(): String? = when (this) {
    is TvArt.Url -> url
    is TvArt.Local -> track.artworkUrl ?: track.coverPath ?: "embedded:" + track.uri.substringBefore("#cue=")
    TvArt.None -> null
}

/** 网易云图片带尺寸参数，只下需要的大小。 */
internal fun neteaseThumb(url: String?, edge: Int = 300): String? =
    url?.takeIf { it.isNotBlank() }?.let { if ('?' in it || "126.net" !in it) it else "$it?param=${edge}y$edge" }

/**
 * 电视版自己的图片加载：内存里按「来源 + 尺寸」缓存解码好的图，网络图片另存一份到磁盘。
 * 同时最多解码 3 张，避免翻页时一下子把弱芯片压满。
 */
internal object TvImages {
    private val memory = object : LruCache<String, Bitmap>(36 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private const val RETRY_MS = 30_000L
    private val gate = Semaphore(3)
    /** 没取到的记一会儿，免得反复试；过了这段时间再试，网络断一下不会让封面一直空着 */
    private val misses = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun cached(source: String, edge: Int): Bitmap? = memory.get("$edge|$source")

    suspend fun load(context: Context, source: String, edge: Int): Bitmap? {
        val key = "$edge|$source"
        memory.get(key)?.let { return it }
        if (misses[key]?.let { SystemClock.elapsedRealtime() - it < RETRY_MS } == true) return null
        return withContext(Dispatchers.IO) {
            gate.withPermit {
                memory.get(key) ?: runCatching { decode(context, source, edge) }.getOrNull()
                    ?.also { memory.put(key, it); misses -= key }
                    ?: run { misses[key] = SystemClock.elapsedRealtime(); null }
            }
        }
    }

    private fun decode(context: Context, source: String, edge: Int): Bitmap? = when {
        source.startsWith("http://") || source.startsWith("https://") -> download(context, source)?.let { decodeFile(it, edge) }
        source.startsWith("embedded:") -> embedded(context, source.removePrefix("embedded:"))?.let { decodeBytes(it, edge) }
        source.startsWith("/") -> decodeFile(File(source), edge)
        else -> context.contentResolver.openInputStream(Uri.parse(source))?.use { it.readBytes() }?.let { decodeBytes(it, edge) }
    }

    private fun download(context: Context, url: String): File? {
        val dir = File(context.cacheDir, "tv-art").apply { mkdirs() }
        val name = MessageDigest.getInstance("MD5").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        val file = File(dir, name)
        if (file.length() > 0) return file.also(com.olbyine.music.data.CacheLimit::used)
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 6_000
        connection.readTimeout = 10_000
        try {
            if (connection.responseCode !in 200..299) return null
            val temp = File(dir, "$name.part")
            connection.inputStream.use { input -> temp.outputStream().use { input.copyTo(it) } }
            temp.renameTo(file)
            com.olbyine.music.data.CacheLimit.wrote(file.length())
        } finally {
            connection.disconnect()
        }
        return file.takeIf { it.length() > 0 }
    }

    private fun embedded(context: Context, uri: String): ByteArray? {
        if (com.olbyine.music.data.RemoteCovers.handles(uri)) return com.olbyine.music.data.RemoteCovers.bytes(uri)
        val retriever = MediaMetadataRetriever()
        return try {
            if (uri.startsWith("/")) retriever.setDataSource(uri) else retriever.setDataSource(context, Uri.parse(uri))
            retriever.embeddedPicture
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun decodeFile(file: File, edge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0) return null
        return BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample(bounds, edge) })
    }

    private fun decodeBytes(bytes: ByteArray, edge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample(bounds, edge) })
    }

    private fun sample(bounds: BitmapFactory.Options, edge: Int): Int {
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= edge && bounds.outHeight / (sample * 2) >= edge) sample *= 2
        return sample
    }
}

@Composable
internal fun rememberTvBitmap(source: String?, edge: Int, keepPrevious: Boolean = false): Bitmap? {
    val context = LocalContext.current.applicationContext
    // 换了来源一定要重新取：以前这里「已经有图就不加载」，播放页切歌后封面和背景一直停在第一首（#53）
    val shown = remember(if (keepPrevious) Unit else source, edge) { mutableStateOf(source?.let { TvImages.cached(it, edge) }) }
    LaunchedEffect(source, edge) { shown.value = source?.let { TvImages.cached(it, edge) ?: TvImages.load(context, it, edge) } }
    return shown.value
}

/** 封面方块：没加载好时是灰底加音符，加载好后淡入。 */
@Composable
internal fun TvCover(art: TvArt, modifier: Modifier, corner: Dp = 12.dp, edge: Int = 256) {
    val source = remember(art) { art.source() }
    val bitmap = rememberTvBitmap(source, edge)
    val image: ImageBitmap? = remember(bitmap) { bitmap?.asImageBitmap() }
    Box(modifier.clip(RoundedCornerShape(corner)).background(TvColors.Card), contentAlignment = Alignment.Center) {
        if (image != null) {
            val fade = remember(source) { Animatable(if (TvImages.cached(source ?: "", edge) != null) 1f else 0f) }
            LaunchedEffect(image) { if (fade.value < 1f) fade.animateTo(1f, tween(220)) }
            Image(image, null, Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }, contentScale = ContentScale.Crop)
        } else {
            Icon(Icons.Rounded.MusicNote, null, Modifier.size(36.dp), tint = TvColors.TextMuted)
        }
    }
}
