package com.olbyine.music.data

object LxTrackRouting {
    /** 先用网易云自己的地址；它明确说放不了（会员、版权、只能试听）时再问自定义源。断网这类错误不换，留给播放器重试 */
    fun officialFirst(official: () -> String, custom: () -> String?): String = try {
        official()
    } catch (refused: RuntimeException) {
        val url = try {
            custom()
        } catch (_: IllegalStateException) {
            null
        }
        url ?: throw refused
    }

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
