package com.olbyine.music.data.tags

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.system.Os
import android.system.OsConstants
import android.webkit.MimeTypeMap
import java.io.File

/** 改源文件之前，看系统让不让写 */
internal sealed interface SourceAccess {
    class Open(val file: ParcelFileDescriptor, val uri: Uri) : SourceAccess

    /** 系统会弹窗问一次「允许修改这个文件吗」 */
    class Ask(val request: IntentSender) : SourceAccess

    /** 要用户重新选一次歌曲所在的文件夹 */
    class PickFolder(val start: Uri?) : SourceAccess

    class Refused(val reason: String) : SourceAccess
}

internal object SourceFiles {
    private const val STORAGE = "com.android.externalstorage.documents"
    private const val DOWNLOADS = "com.android.providers.downloads.documents"
    const val READ_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    /** 导入时把写权限一起留下，以后改源文件就不用再问；给不了写权限的只留读权限 */
    fun persist(context: Context, uri: Uri) {
        val resolver = context.contentResolver
        runCatching { resolver.takePersistableUriPermission(uri, READ_WRITE) }
            .recoverCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    fun open(context: Context, source: Uri): SourceAccess {
        if (source.scheme == "file") {
            val file = File(source.path.orEmpty())
            if (!file.exists()) return SourceAccess.Refused(MISSING)
            return runCatching { SourceAccess.Open(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE), source) }
                .getOrDefault(SourceAccess.Refused(DENIED))
        }
        val resolver = context.contentResolver
        if (runCatching { resolver.openFileDescriptor(source, "r")!!.close() }.isFailure) return SourceAccess.Refused(MISSING)
        for (uri in listOf(source) + throughFolders(context, source)) writable(context, uri).getOrNull()?.let { return SourceAccess.Open(it, uri) }
        val media = mediaUri(context, source)
        if (media != null) {
            val attempt = writable(context, media)
            attempt.getOrNull()?.let { return SourceAccess.Open(it, media) }
            val asks = source.authority != STORAGE || isSystemAudio(source)
            val denied = attempt.exceptionOrNull()
            if (asks && Build.VERSION.SDK_INT >= 30) {
                runCatching { MediaStore.createWriteRequest(resolver, listOf(media)).intentSender }.getOrNull()?.let { return SourceAccess.Ask(it) }
            } else if (asks && denied is RecoverableSecurityException) {
                return SourceAccess.Ask(denied.userAction.actionIntent.intentSender)
            }
        }
        return if (source.authority == STORAGE) SourceAccess.PickFolder(parentFolder(source)) else SourceAccess.Refused(DENIED)
    }

    /** [folder] 是不是装着 [source] 的那个文件夹（或者它的上层） */
    fun covers(folder: Uri, source: Uri): Boolean = runCatching {
        if (folder.authority != source.authority) return false
        val tree = DocumentsContract.getTreeDocumentId(folder)
        val document = DocumentsContract.getDocumentId(source)
        document.startsWith(if (tree.endsWith(':')) tree else "$tree/")
    }.getOrDefault(false)

    private fun writable(context: Context, uri: Uri): Result<ParcelFileDescriptor> = runCatching {
        val file = context.contentResolver.openFileDescriptor(uri, "rw") ?: error("打不开")
        // 有的网盘应用给的是一根管道，只能从头读到尾，没法改
        runCatching { Os.lseek(file.fileDescriptor, 0, OsConstants.SEEK_SET) }.onFailure { file.close() }.getOrThrow()
        file
    }

    private fun throughFolders(context: Context, source: Uri): List<Uri> = runCatching {
        context.contentResolver.persistedUriPermissions
            .filter { it.isWritePermission && DocumentsContract.isTreeUri(it.uri) && covers(it.uri, source) }
            .map { DocumentsContract.buildDocumentUriUsingTree(it.uri, DocumentsContract.getDocumentId(source)) }
            .filter { it != source }
    }.getOrDefault(emptyList())

    /** 换成媒体库里的地址，系统才肯弹窗问用户 */
    private fun mediaUri(context: Context, source: Uri): Uri? = runCatching {
        if (source.authority == DOWNLOADS) {
            val id = DocumentsContract.getDocumentId(source).removePrefix("msf:").toLong()
            return ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
        }
        val uri = if (source.authority == MediaStore.AUTHORITY) source else MediaStore.getMediaUri(context, source) ?: return null
        val parts = uri.pathSegments
        ContentUris.withAppendedId(MediaStore.Audio.Media.getContentUri(parts.first()), parts.last().toLong())
    }.getOrNull()

    /** 系统媒体库只把它认识的格式当音频，其它的弹不出那个询问 */
    private fun isSystemAudio(source: Uri): Boolean {
        val extension = source.lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)?.startsWith("audio/") == true
    }

    private fun parentFolder(source: Uri): Uri? = runCatching {
        val document = DocumentsContract.getDocumentId(source)
        val parent = document.substringBeforeLast('/', document.substringBefore(':') + ":")
        DocumentsContract.buildDocumentUri(source.authority, parent)
    }.getOrNull()

    private const val MISSING = "找不到源文件，可能已经被移走或删除"
    private const val DENIED = "系统不让修改这个位置的文件"
}
