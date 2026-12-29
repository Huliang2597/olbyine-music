package com.olbyine.music.data


/** 洛雪音乐播放时的取地址方式，设置页可切换，用来避开被风控拦截的那个源。 */
object LxPlaybackSource {
    const val AUTO = "auto"
    const val BUILTIN = "builtin"
    const val CUSTOM = "custom"

    fun normalize(value: String?): String = when (value) {
        BUILTIN -> BUILTIN
        CUSTOM -> CUSTOM
        else -> AUTO
    }
}

object LxTrackRouting {
    fun isImportedNetease(id: String?, uri: String?): Boolean = id?.startsWith("ncm:") == true &&
        uri?.startsWith("ncm://") == true &&
        uri.substringBefore('#').substringAfter('?', "").split('&').any { it == "lx=1" }

    fun favoriteId(id: String?, uri: String?): Long? = when {
        id?.startsWith("kw:") == true -> id.removePrefix("kw:").toLongOrNull()?.takeIf { it > 0L }
        isImportedNetease(id, uri) -> id?.removePrefix("ncm:")?.toLongOrNull()?.takeIf { it > 0L }?.let { -it }
        else -> null
    }

    fun sameRoute(requestedId: String, requestedUri: String, currentId: String?, currentUri: String?): Boolean =
        requestedId.isNotBlank() && requestedId == currentId &&
            isImportedNetease(requestedId, requestedUri) == isImportedNetease(currentId, currentUri)
}
