package com.olbyine.music.data

/** 音源被限制时不报错，而是给一小段提示音当成歌曲；按文件大小和歌曲时长对不对得上来认 */
object PromptAudio {
    private const val MIN_KBPS = 40L
    private const val MIN_BYTES = 300_000L

    fun matches(totalBytes: Long, durationMs: Long): Boolean = when {
        totalBytes <= 0L -> false
        durationMs <= 0L -> totalBytes < MIN_BYTES
        durationMs < 30_000L -> false
        else -> totalBytes * 8 / durationMs < MIN_KBPS
    }

    /** 只取了开头一段时，从响应头里找整个文件的大小；不知道返回 0 */
    fun totalBytes(code: Int, contentRange: String?, contentLength: String?): Long =
        (if (code == 206) contentRange?.substringAfterLast('/', "") else contentLength)?.trim()?.toLongOrNull() ?: 0L
}
