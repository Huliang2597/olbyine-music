package com.olbyine.music.data

/** 洛雪歌曲从哪里取地址，播放和下载共用 */
object LxPlaybackSource {
    const val AUTO = "auto"
    const val BUILTIN = "builtin"
    const val CUSTOM = "custom"

    val OPTIONS = listOf(AUTO to "自动", BUILTIN to "仅内置源", CUSTOM to "仅自定义源")

    fun normalize(value: String?): String = OPTIONS.firstOrNull { it.first == value }?.first ?: AUTO

    /** 自定义源没取到地址时给用户的说明；返回 null 表示可以接着用内置源 */
    fun failure(mode: String, hasScript: Boolean): String? = when {
        mode != CUSTOM -> null
        !hasScript -> "还没有启用自定义源。请先启用一个，或把「播放音源」改回自动"
        else -> "自定义源没有返回可用的地址。当前设为仅用自定义源，可把「播放音源」改回自动"
    }
}
