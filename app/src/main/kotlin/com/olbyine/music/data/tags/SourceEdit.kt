package com.olbyine.music.data.tags

import android.content.IntentSender
import android.net.Uri
import com.olbyine.music.data.Track

/** 「写入源文件」的结果 */
internal sealed interface SourceEdit {
    data object Done : SourceEdit

    /** 源文件里本来就是这些内容 */
    data object Unchanged : SourceEdit

    class Ask(val request: IntentSender) : SourceEdit

    class PickFolder(val start: Uri?) : SourceEdit

    class Failed(val reason: String) : SourceEdit
}

/** 这首歌为什么不能直接改源文件；能改返回 null */
internal fun Track.sourceEditObstacle(): String? = when {
    isOnline -> "在线歌曲没有可以修改的源文件"
    uri.startsWith("http://") || uri.startsWith("https://") -> "网盘里的歌不能直接改源文件"
    "#cue=" in uri -> "这首歌是从整轨文件里分出来的，没有单独的源文件"
    !SourceTagEditor.supports(displayName) -> "${displayName.substringAfterLast('.', "这种").uppercase(java.util.Locale.ROOT)} 格式还不能直接改源文件"
    else -> null
}
