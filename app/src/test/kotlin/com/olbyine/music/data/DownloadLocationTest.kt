package com.olbyine.music.data

import android.app.Application
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** 用磁盘目录模拟系统的文件服务 */
class DiskDocuments : DocumentsProvider() {
    private val base get() = File(context!!.cacheDir, "disk")
    private fun file(id: String) = File(base, id.substringAfter(':'))
    private fun id(file: File) = "primary:" + file.relativeTo(base).path
    private fun rows(files: List<File>) = MatrixCursor(
        arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE),
    ).apply {
        files.forEach { addRow(arrayOf<Any>(id(it), it.name, if (it.isDirectory) Document.MIME_TYPE_DIR else "application/octet-stream", it.length())) }
    }

    override fun onCreate() = true
    override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(arrayOf("root_id"))
    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val all = rows(listOf(file(documentId)))
        val wanted = projection ?: return all
        all.moveToFirst()
        return MatrixCursor(wanted).apply { addRow(wanted.map { all.getString(all.getColumnIndexOrThrow(it)) }) }
    }
    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor =
        rows(file(parentDocumentId).listFiles()?.toList() ?: throw java.io.FileNotFoundException(parentDocumentId))
    override fun isChildDocument(parentDocumentId: String, documentId: String) = documentId.startsWith(parentDocumentId)
    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val target = File(file(parentDocumentId), displayName)
        if (mimeType == Document.MIME_TYPE_DIR) target.mkdir() else target.createNewFile()
        return id(target)
    }
    override fun deleteDocument(documentId: String) { file(documentId).deleteRecursively() }
    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor =
        ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.parseMode(mode))
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, application = Application::class)
class DownloadLocationTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val folder = File(context.cacheDir, "disk/Music/下载")
    private val uri = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "primary:Music/下载")
    private val location by lazy { DownloadLocation(context) }

    @Before
    fun prepare() {
        File(context.cacheDir, "disk").deleteRecursively()
        folder.mkdirs()
        Robolectric.buildContentProvider(DiskDocuments::class.java).create(
            ProviderInfo().apply {
                authority = AUTHORITY
                exported = true
                grantUriPermissions = true
                readPermission = android.Manifest.permission.MANAGE_DOCUMENTS
                writePermission = android.Manifest.permission.MANAGE_DOCUMENTS
            },
        )
    }

    private fun record(audio: String, folderUri: String?, name: String = "内部存储/Music/下载") =
        DownloadRecord(1, "歌", "人", "", "", name, 1, "", audio, null, null, 0, folderUri = folderUri)

    @Test
    fun remembersChosenFolderAndResets() {
        assertNull(location.open())
        location.choose(uri)
        assertEquals("内部存储/Music/下载", location.folder.value.label)
        assertEquals(uri.toString(), DownloadLocation(context).folder.value.treeUri)
        location.reset()
        assertEquals(NeteaseDownloader.FOLDER, location.folder.value.label)
        assertTrue(uri.toString() in DownloadLocation.usedTrees(context))
    }

    @Test
    fun missingFolderIsReportedInsteadOfSavingElsewhere() {
        location.choose(uri)
        folder.deleteRecursively()
        assertTrue(runCatching { location.open() }.exceptionOrNull()?.message.orEmpty().contains("重新选择"))
    }

    @Test
    fun sameNameGetsNumberedAndContentIsWritten() {
        location.choose(uri)
        val tree = location.open()!!
        val bytes = ByteArray(300_000) { it.toByte() }
        fun save() = tree.write(tree.root, "人 - 歌", "flac", "audio/flac", false, bytes.size.toLong()) { bytes.inputStream() }.first
        assertEquals("人 - 歌.flac", save())
        assertEquals("人 - 歌 (2).flac", save())
        assertTrue(bytes.contentEquals(File(folder, "人 - 歌 (2).flac").readBytes()))
    }

    @Test
    fun deletingKeepsFolderUntilItIsEmpty() = runBlocking {
        location.choose(uri)
        val tree = location.open()!!
        val downloader = NeteaseDownloader(context, location)
        val own = tree.folder("人 - 歌")
        val saved = tree.write(own, "人 - 歌", "mp3", "audio/mpeg", false, 3) { byteArrayOf(1, 2, 3).inputStream() }.second
        File(folder, "人 - 歌/我的笔记.txt").writeText("x")
        downloader.deleteFiles(record(saved.toString(), own.toString()))
        assertEquals(listOf("我的笔记.txt"), File(folder, "人 - 歌").list()!!.toList())
        File(folder, "人 - 歌/我的笔记.txt").delete()
        downloader.deleteFiles(record(saved.toString(), own.toString()))
        assertFalse(File(folder, "人 - 歌").exists())
        assertTrue(folder.exists())
    }

    @Test
    fun recognisesFilesAlreadyInChosenFolder() = runBlocking {
        location.choose(uri)
        File(folder, "人 - 甲.flac").writeText("x")
        File(folder, "人 - 乙").mkdir()
        File(folder, "人 - 乙/人 - 乙.mp3").writeText("x")
        File(folder, "人 - 丙").mkdir()
        val songs = listOf("甲", "乙", "丙").mapIndexed { index, title ->
            NeteaseSong(id = index + 1L, title = title, artists = listOf("人"), album = "", coverUrl = null, durationMs = 1_000, unavailable = false)
        }
        assertEquals(setOf(1L, 2L), NeteaseDownloader(context, location).alreadyDownloaded(songs, emptyList()))
    }

    @Test
    fun keepsRecordsOfLxSongs() {
        val records = DownloadRecords(context)
        records.clear()
        val lx = KuwoSong(228908, "洛雪", "人", "", 1_000, null)
        val netease = KuwoSong(186016, "网易", "人", "", 1_000, null, source = "wy")
        listOf(lx, netease).forEachIndexed { index, song -> records.add(record("content://a/$index", null).copy(songId = song.downloadId, title = song.title, at = index + 1L)) }
        assertEquals(listOf("网易", "洛雪"), DownloadRecords(context).all().map { it.title })
        records.remove(lx.downloadId)
        assertEquals(listOf("网易"), records.all().map { it.title })
    }

    @Test
    fun recoversRecordsFromFiles() = runBlocking {
        location.choose(uri)
        File(folder, "人 - 甲.flac").writeText("xx")
        File(folder, "人 - 乙").mkdir()
        listOf("mp3", "lrc", "jpg").forEach { File(folder, "人 - 乙/人 - 乙.$it").writeText("x") }
        val songs = listOf(-1L to "甲", -2L to "乙", -3L to "丙").map { (id, title) ->
            NeteaseSong(id = id, title = title, artists = listOf("人"), album = "", coverUrl = null, durationMs = 1_000, unavailable = false)
        }
        val downloader = NeteaseDownloader(context, location)
        val (single, own) = downloader.recoverRecords(songs, emptyList()).also { assertEquals(2, it.size) }
        assertEquals(listOf(-1L, "人 - 甲.flac", "内部存储/Music/下载", 2L, "lossless", null), listOf(single.songId, single.fileName, single.folder, single.bytes, single.level, single.folderUri))
        assertEquals("内部存储/Music/下载/人 - 乙", own.folder)
        assertTrue(own.lyricsUri != null && own.coverUri != null)
        // 已经有记录的不重复补；同一个文件换个编号也不再补
        assertTrue(downloader.recoverRecords(songs, listOf(single, own)).isEmpty())
        assertTrue(downloader.recoverRecords(songs.map { it.copy(id = -it.id) }, listOf(single, own)).isEmpty())
        // 补回来的记录能照常删干净，不碰别的文件
        downloader.deleteFiles(own)
        assertEquals(listOf("人 - 甲.flac"), folder.list()!!.toList())
    }

    @Test
    fun sharedDownloadFolderIsNeverTreatedAsOneSongsFolder() {
        assertFalse(NeteaseDownloader.isSongFolder("Download/Olbyine"))
        assertFalse(NeteaseDownloader.isSongFolder("Download/Olbyine/"))
        assertFalse(NeteaseDownloader.isSongFolder("Download/Olbyine/.."))
        assertFalse(NeteaseDownloader.isSongFolder("内部存储/Music"))
        assertTrue(NeteaseDownloader.isSongFolder("Download/Olbyine/人 - 歌"))
    }

    private companion object { const val AUTHORITY = "com.android.externalstorage.documents" }
}
