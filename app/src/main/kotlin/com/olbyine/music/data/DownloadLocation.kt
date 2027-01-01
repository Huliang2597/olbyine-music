package com.olbyine.music.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.InputStream

/** 下载位置；treeUri 为空就是默认的 Download/Olbyine */
data class DownloadFolder(val treeUri: String?, val label: String)

/**
 * 用户自己选的下载文件夹。授权只在这台设备上有效，所以单独存，不进备份。
 * 换过位置后以前的授权也留着：旧文件还要能检查和删除。
 */
class DownloadLocation(private val context: Context) {
    private val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _folder = MutableStateFlow(load())
    val folder: StateFlow<DownloadFolder> = _folder

    private fun load(): DownloadFolder {
        val tree = preferences.getString(KEY_TREE, null)?.takeIf(String::isNotBlank)
        return DownloadFolder(tree, if (tree == null) NeteaseDownloader.FOLDER else preferences.getString(KEY_LABEL, null).orEmpty().ifBlank { "自选文件夹" })
    }

    fun choose(uri: Uri) {
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        DownloadTree(context, uri, "").check()
        preferences.edit()
            .putString(KEY_TREE, uri.toString())
            .putString(KEY_LABEL, treeLabel(context, uri))
            .putStringSet(KEY_USED, usedTrees(context) + uri.toString())
            .apply()
        _folder.value = load()
    }

    fun reset() {
        preferences.edit().remove(KEY_TREE).remove(KEY_LABEL).apply()
        _folder.value = load()
    }

    /** 默认位置返回 null；自选的文件夹打不开时直接报错，不会悄悄存到别处 */
    internal fun open(): DownloadTree? {
        val current = _folder.value
        val uri = current.treeUri ?: return null
        return DownloadTree(context, Uri.parse(uri), current.label).also { it.check() }
    }

    companion object {
        private const val PREFS = "download_location"
        private const val KEY_TREE = "tree"
        private const val KEY_LABEL = "label"
        private const val KEY_USED = "used"

        fun usedTrees(context: Context): Set<String> =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_USED, emptySet()).orEmpty().toSet()
    }
}

/** 文件夹授权的可读路径，如「内部存储/Music/下载」 */
internal fun treeLabel(context: Context, uri: Uri): String {
    val id = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
    val (volume, path) = id?.split(':', limit = 2)?.let { it.getOrNull(0) to it.getOrNull(1) } ?: (null to null)
    if (volume != null && path != null) return (if (volume == "primary") "内部存储" else volume) + if (path.isBlank()) "" else "/$path"
    return runCatching { DocumentFile.fromTreeUri(context, uri)?.name }.getOrNull()?.takeIf(String::isNotBlank) ?: uri.lastPathSegment.orEmpty()
}

/** 往用户授权的文件夹里写文件 */
internal class DownloadTree(context: Context, private val tree: Uri, val label: String) {
    private val resolver = context.contentResolver
    val root: Uri = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    data class Entry(val uri: Uri, val directory: Boolean)

    fun check() {
        runCatching { list(root) }.getOrElse { throw IllegalStateException("下载位置打不开了，请到 设置 → 在线服务 → 下载位置 重新选择", it) }
    }

    fun list(directory: Uri): Map<String, Entry> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(directory))
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        val cursor = resolver.query(children, columns, null, null) ?: error("无法读取文件夹")
        return cursor.use {
            val found = LinkedHashMap<String, Entry>()
            while (it.moveToNext()) {
                val id = it.getString(0) ?: continue
                found[it.getString(1) ?: continue] =
                    Entry(DocumentsContract.buildDocumentUriUsingTree(tree, id), it.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR)
            }
            found
        }
    }

    fun folder(name: String): Uri = synchronized(lock) {
        list(root)[name]?.takeIf(Entry::directory)?.uri
            ?: DocumentsContract.createDocument(resolver, root, DocumentsContract.Document.MIME_TYPE_DIR, name)
            ?: error("无法在下载位置中新建文件夹")
    }

    /** 新建 [stem].[extension] 并写入；重名时 [replace] 为真就覆盖，否则加「 (2)」。返回实际的文件名和地址 */
    fun write(directory: Uri, stem: String, extension: String, mime: String, replace: Boolean, size: Long, source: () -> InputStream): Pair<String, Uri> {
        // 系统文件服务会按类型改扩展名（.lrc 变 .lrc.txt），用通用类型才会原样保留
        val type = if (root.authority == EXTERNAL_STORAGE) "application/octet-stream" else mime
        val (name, uri) = synchronized(lock) {
            val existing = list(directory)
            var wanted = "$stem.$extension"
            if (replace) {
                existing[wanted]?.let { runCatching { DocumentsContract.deleteDocument(resolver, it.uri) } }
            } else {
                var index = 2
                while (wanted in existing && index < 1_000) wanted = "$stem (${index++}).$extension"
            }
            val created = DocumentsContract.createDocument(resolver, directory, type, wanted) ?: error("无法在下载位置中创建文件")
            (text(created, DocumentsContract.Document.COLUMN_DISPLAY_NAME) ?: wanted) to created
        }
        try {
            (resolver.openOutputStream(uri) ?: error("无法写入下载文件")).use { output -> source().use { it.copyTo(output, 128 * 1024) } }
            val written = text(uri, DocumentsContract.Document.COLUMN_SIZE)?.toLongOrNull()
            // 有些网盘类应用一时报不出大小（0），这时不能算失败
            if (written != null && written > 0L && written != size) error("写入的文件不完整")
        } catch (error: Throwable) {
            runCatching { DocumentsContract.deleteDocument(resolver, uri) }
            throw error
        }
        return name to uri
    }

    private fun text(uri: Uri, column: String): String? = runCatching {
        resolver.query(uri, arrayOf(column), null, null)?.use { if (it.moveToFirst() && !it.isNull(0)) it.getString(0) else null }
    }.getOrNull()

    fun number(uri: Uri, column: String): Long = text(uri, column)?.toLongOrNull() ?: 0L

    /** 文件夹里什么都没有了才删 */
    fun deleteIfEmpty(directory: Uri) {
        synchronized(lock) {
            if (list(directory).isEmpty()) DocumentsContract.deleteDocument(resolver, directory)
        }
    }

    private companion object {
        const val EXTERNAL_STORAGE = "com.android.externalstorage.documents"
        val lock = Any()
    }
}
