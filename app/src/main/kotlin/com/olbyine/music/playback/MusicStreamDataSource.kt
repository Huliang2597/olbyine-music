package com.olbyine.music.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.olbyine.music.diagnostics.VerboseLog
import java.io.IOException

/**
 * 渐进式在线歌曲在同一个 MediaPeriod 内可能重开多次。只保存实体信息，不缓存播放地址。
 * 分段请求始终由原解析器签发新地址，Media3 的 Loader 负责取消、退避和从提取器的读点续读。
 */
@OptIn(UnstableApi::class)
internal class MusicStreamDataSource(
    private val upstream: DataSource,
    /** 打不开真正的下载地址时调用（不是断网），下次取地址就能换个节点 */
    private val onUnreachable: (Uri, String) -> Unit = { _, _ -> },
) : DataSource by upstream {
    private var song: Uri? = null
    private var total = UNKNOWN
    private var entityTag: String? = null
    private var cursor = 0L
    private var end = UNKNOWN

    override fun open(dataSpec: DataSpec): Long {
        end = UNKNOWN
        val uri = dataSpec.uri
        val length = try {
            upstream.open(dataSpec)
        } catch (error: HttpDataSource.HttpDataSourceException) {
            onUnreachable(uri, error.dataSpec.uri.toString())
            throw error
        }
        if (uri.scheme != "ncm" && uri.scheme != "kw" || dataSpec.httpMethod != DataSpec.HTTP_METHOD_GET) return length
        if (uri != song || dataSpec.position == 0L) {
            song = uri
            total = UNKNOWN
            entityTag = null
        }
        cursor = dataSpec.position
        val headers = upstream.responseHeaders
        fun header(name: String) = headers.entries.firstOrNull { it.key.equals(name, true) }?.value?.firstOrNull()?.trim()
        val range = header("Content-Range")?.let { RANGE.matchEntire(it) }
        val first = range?.groupValues?.get(1)?.toLongOrNull()
        if (first != null && first != cursor) throw IOException("音频续读位置不匹配")
        val tag = header("ETag")?.takeIf { it.startsWith('"') && it.endsWith('"') }
        // HTTP 200 忽略 Range 时 DefaultHttpDataSource 已跳过前面的字节，length 只代表剩余长度。
        val size = range?.groupValues?.get(3)?.toLongOrNull()
            ?: if (range == null && dataSpec.length == UNKNOWN && length >= 0L) cursor + length else UNKNOWN
        if ((total >= 0L && size >= 0L && total != size) || (entityTag != null && tag != null && tag != entityTag)) {
            // 续签拿到了不同的编码文件。让服务按播放时间重新打开，禁止把新数据拼到旧文件的字节偏移上。
            throw ParserException.createForMalformedContainer("续读时音频文件已变化", null)
        }
        if (size >= 0L) total = size
        if (tag != null) entityTag = tag
        if (total >= 0L && cursor > total) throw IOException("续读位置超过音频长度")
        end = when {
            dataSpec.length == UNKNOWN -> total
            total == UNKNOWN -> cursor + dataSpec.length
            else -> minOf(total, cursor + dataSpec.length)
        }
        return if (end >= cursor) end - cursor else length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (end == UNKNOWN || length == 0) return upstream.read(buffer, offset, length)
        if (cursor >= end) return C.RESULT_END_OF_INPUT
        val n = upstream.read(buffer, offset, minOf(length.toLong(), end - cursor).toInt())
        if (n <= 0) {
            VerboseLog.w("OlbyineRetry", "stream interrupted remainingBytes=${end - cursor}")
            throw IOException("音频连接提前结束")
        }
        cursor += n
        return n
    }

    private companion object {
        const val UNKNOWN = -1L
        val RANGE = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)
    }
}
