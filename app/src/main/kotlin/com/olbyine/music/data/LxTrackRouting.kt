package com.olbyine.music.data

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
