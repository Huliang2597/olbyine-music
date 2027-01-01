package com.olbyine.music.data

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 用一个真实目录冒充系统的文件选择器，走完整的「启动时自动扫描」流程。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class AutoScanImportTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val options = ImportOptions(minDurationMs = 0L)

    /** Robolectric 走的是旧的查询接口，系统的 DocumentsProvider 不接，所以自己按同样的地址格式应答 */
    class Folder : ContentProvider() {
        override fun onCreate() = true
        private fun file(uri: Uri) = DocumentsContract.getDocumentId(uri).let { if (it == "root") root else File(root, it) }
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor {
            val rows = MatrixCursor(arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE,
            ))
            val items = if (uri.toString().endsWith("/children")) file(uri).listFiles().orEmpty().sortedBy { it.name } else listOf(file(uri))
            items.forEach { item ->
                val id = if (item == root) "root" else item.relativeTo(root).path
                rows.addRow(arrayOf<Any?>(id, item.name, if (item.isDirectory) DocumentsContract.Document.MIME_TYPE_DIR else "audio/wav", item.length()))
            }
            return rows
        }
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor = ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY)
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    }

    private fun song(path: String, seconds: Int = 60) {
        val rate = 8_000
        val data = rate * 2 * seconds
        val head = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + data).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(data)
        File(root, path).apply { parentFile!!.mkdirs(); writeBytes(head.array() + ByteArray(data)) }
    }

    private fun scan(library: MusicLibraryRepository, options: ImportOptions = this.options): Pair<Int, Int?> = runBlocking {
        var found: Int? = null
        library.importNewSongs(options) { found = it }.imported to found
    }

    @Test
    fun `只导入没见过的歌，删掉的不会回来`() = runBlocking {
        root = File(context.cacheDir, "tree").apply { deleteRecursively(); mkdirs() }
        Robolectric.buildContentProvider(Folder::class.java).create(AUTHORITY)
        val tree: Uri = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "root")
        context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        song("甲 - 一.wav")
        song("里面/乙 - 二.wav")

        val library = MusicLibraryRepository(context)
        library.loaded.first { it }
        assertEquals(2 to 2, scan(library))
        assertEquals(setOf("一", "二"), library.tracks.value.mapTo(HashSet()) { it.title })
        assertEquals("没有新歌时不打扰", 0 to null, scan(library))

        library.delete(library.tracks.value.single { it.title == "一" }.id)
        song("里面/丙 - 三.wav")
        assertEquals("只有新加的那首", 1 to 1, scan(library))
        assertEquals(setOf("二", "三"), library.tracks.value.mapTo(HashSet()) { it.title })

        // 太短被跳过的，下次启动不再重新读
        song("提示音.wav", seconds = 2)
        assertEquals(0 to 1, scan(library, ImportOptions(minDurationMs = 30_000L)))
        assertEquals(0 to null, scan(library, ImportOptions(minDurationMs = 30_000L)))

        // 手动扫描照旧能把删掉的加回来
        assertEquals(1, library.importFolders(listOf(MusicLibraryRepository.ScanTarget(tree)), ImportOptions(minDurationMs = 30_000L)).imported)
        assertEquals(setOf("一", "二", "三"), library.tracks.value.mapTo(HashSet()) { it.title })
    }

    companion object {
        const val AUTHORITY = "olbyine.test.documents"
        lateinit var root: File
    }
}
