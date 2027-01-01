package com.olbyine.music.data.tags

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
import com.olbyine.music.data.CoverPicture
import com.olbyine.music.data.ImportOptions
import com.olbyine.music.data.MusicLibraryRepository
import com.olbyine.music.data.Track
import com.olbyine.music.playback.RandomReader
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile

/** 从曲库里点「保存」和「写入源文件」走到底：文件、曲库、权限 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SourceEditLibraryTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    class Folder : ContentProvider() {
        override fun onCreate() = true
        private fun file(uri: Uri) = DocumentsContract.getDocumentId(uri).let { if (it == "root") root else File(root, it.removePrefix("root/")) }
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor {
            val rows = MatrixCursor(arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE,
            ))
            val items = if (uri.toString().endsWith("/children")) file(uri).listFiles().orEmpty().sortedBy { it.name } else listOf(file(uri))
            items.forEach { item -> rows.addRow(arrayOf<Any?>(if (item == root) "root" else "root/" + item.name, item.name, if (item.isDirectory) DocumentsContract.Document.MIME_TYPE_DIR else "audio/wav", item.length())) }
            return rows
        }
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            if ('w' in mode && !writable) throw SecurityException("只读")
            return ParcelFileDescriptor.open(file(uri), if ('w' in mode) ParcelFileDescriptor.MODE_READ_WRITE else ParcelFileDescriptor.MODE_READ_ONLY)
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    }

    private fun picture(width: Int, height: Int): ByteArray {
        val pixels = IntArray(width * height) { (it % width * 7 + it / width * 13) or (0xFF shl 24) }
        val image = android.graphics.Bitmap.createBitmap(pixels, width, height, android.graphics.Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().also { image.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    private fun imported(): Pair<MusicLibraryRepository, Track> = runBlocking {
        root = File(context.cacheDir, "tree").apply { deleteRecursively(); mkdirs() }
        writable = true
        Robolectric.buildContentProvider(Folder::class.java).create(AUTHORITY)
        val rate = 8_000
        val data = rate * 2 * 60
        val head = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + data).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(data)
        File(root, "一.wav").writeBytes(head.array() + ByteArray(data) { it.toByte() })
        val tree = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "root")
        val library = MusicLibraryRepository(context)
        library.loaded.first { it }
        library.importFolder(tree, ImportOptions(minDurationMs = 0L))
        library to library.tracks.value.single()
    }

    private val file get() = File(root, "一.wav")
    private fun tags() = RandomAccessFile(file, "r").use { SourceTagEditor.read(RandomReader(it.channel), file.name) }
    private fun MusicLibraryRepository.write(track: Track, title: String, artist: String, album: String, cover: ByteArray?) =
        runBlocking { writeSource(track.id, title, artist, album, cover) { it() } }

    @Test
    fun `保存只改曲库，封面也换上`() = runBlocking {
        val (library, track) = imported()
        val before = file.readBytes()
        library.saveEdit(track.id, "新名", "新歌手", "", picture(300, 200))
        val saved = library.tracks.value.single()
        assertEquals(listOf("新名", "新歌手", "未知专辑"), listOf(saved.title, saved.artist, saved.album))
        assertTrue(File(saved.coverPath!!).exists() && saved.editedAt > 0)
        assertArrayEquals(before, file.readBytes())
        library.saveEdit(track.id, "新名", "新歌手", "", picture(310, 200))
        assertTrue("换掉的旧封面没删", !File(saved.coverPath!!).exists())
    }

    @Test
    fun `写入源文件后文件和曲库一致`() {
        val (library, track) = imported()
        val before = file.readBytes()
        val cover = picture(300, 300)
        assertEquals(SourceEdit.Done, library.write(track, "新名", "未知艺术家", "专辑", cover))
        assertEquals(listOf("新名"), tags()[TagField.TITLE])
        assertEquals("占位文字不能写进文件", emptyList<String>(), tags()[TagField.ARTIST])
        assertEquals(listOf("专辑"), tags()[TagField.ALBUM])
        assertArrayEquals(cover, tags().cover)
        assertArrayEquals(before.copyOfRange(44, before.size), file.readBytes().copyOfRange(44, before.size))
        val saved = library.tracks.value.single()
        assertEquals("新名", saved.title)
        assertEquals(file.length(), saved.sizeBytes)
        assertNotNull(saved.coverPath)
        assertEquals(SourceEdit.Unchanged, library.write(saved, "新名", "未知艺术家", "专辑", null))
    }

    @Test
    fun `之前换过的封面会一起写进去，大图不会被曲库里的小图盖掉`() {
        val (library, track) = imported()
        val large = picture(1500, 1500)
        runBlocking { library.saveEdit(track.id, "名", "人", "辑", large) }
        assertEquals(SourceEdit.Done, library.write(track, "名", "人", "辑", null))
        assertNotNull(tags().cover)
        assertEquals(SourceEdit.Done, library.write(track, "名", "人", "辑", large))
        assertArrayEquals(large, tags().cover)
        assertEquals(SourceEdit.Done, library.write(track, "名二", "人", "辑", null))
        assertArrayEquals(large, tags().cover)
    }

    @Test
    fun `没有写权限时文件和曲库都不动`() {
        val (library, track) = imported()
        val before = file.readBytes()
        writable = false
        assertTrue(library.write(track, "新名", "人", "辑", null) is SourceEdit.Failed)
        assertArrayEquals(before, file.readBytes())
        assertEquals(track.title, library.tracks.value.single().title)
        file.delete()
        assertTrue("找不到" in (library.write(track, "新名", "人", "辑", null) as SourceEdit.Failed).reason)
    }

    @Test
    fun `没有源文件的歌说明原因`() {
        val (_, track) = imported()
        assertNull(track.sourceEditObstacle())
        assertTrue("在线" in track.copy(uri = "ncm://1").sourceEditObstacle()!!)
        assertTrue("网盘" in track.copy(uri = "https://a/b.flac").sourceEditObstacle()!!)
        assertTrue("整轨" in track.copy(uri = track.uri + "#cue=2").sourceEditObstacle()!!)
        assertTrue("WMA" in track.copy(displayName = "a.wma").sourceEditObstacle()!!)
    }

    @Test
    fun `重新选的文件夹要装着这首歌，而且不进扫描列表`() {
        val (library, _) = imported()
        val storage = "com.android.externalstorage.documents"
        fun tree(id: String) = DocumentsContract.buildTreeDocumentUri(storage, id)
        val song = DocumentsContract.buildDocumentUri(storage, "primary:Music/Jay/a.mp3")
        assertTrue(SourceFiles.covers(tree("primary:Music"), song) && SourceFiles.covers(tree("primary:"), song))
        assertTrue(!SourceFiles.covers(tree("primary:Mus"), song) && !SourceFiles.covers(tree("1234-5678:Music"), song))
        val track = library.tracks.value.single().copy(uri = song.toString())
        val folders = library.grantedFolders().size
        assertTrue(!library.allowEditing(tree("primary:Download"), track))
        assertTrue(library.allowEditing(tree("primary:Music"), track))
        assertEquals(folders, library.grantedFolders().size)
        assertTrue(context.contentResolver.persistedUriPermissions.any { it.uri == tree("primary:Music") && it.isWritePermission })
    }

    @Test
    fun `选来的图片统一成能用的封面`() {
        val small = picture(500, 400)
        assertArrayEquals(small, CoverPicture.tidy(small))
        val big = CoverPicture.tidy(picture(3200, 1600))
        assertEquals(1600 to 800, imageSize(big))
        // 手机竖着拍的照片，方向只写在 EXIF 里
        val exif = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), 0, 34) + "Exif\u0000\u0000".toByteArray() +
            byteArrayOf(0x4D, 0x4D, 0, 42, 0, 0, 0, 8, 0, 1, 1, 0x12, 0, 3, 0, 0, 0, 1, 0, 6, 0, 0, 0, 0, 0, 0)
        val turned = small.copyOf(2) + exif + small.copyOfRange(2, small.size)
        assertEquals(400 to 500, imageSize(CoverPicture.tidy(turned)))
        assertTrue(runCatching { CoverPicture.tidy(ByteArray(100)) }.isFailure)
    }

    private companion object {
        const val AUTHORITY = "test.source.folder"
        lateinit var root: File
        var writable = true
    }
}
