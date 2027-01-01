package com.olbyine.music.data

import android.app.Application
import android.content.Context
import org.robolectric.RuntimeEnvironment
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

/** 内嵌歌词优先于同文件夹的歌词文件，并且能在几份歌词之间来回切换 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, application = Application::class)
class EmbeddedFirstTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val folder = File(context.cacheDir, "music").apply { mkdirs() }
    private val inside = "[00:01.00]内嵌第一句\n[00:05.00]内嵌第二句"
    private val beside = "[00:01.00]文件第一句\n[00:05.00]文件第二句"

    @Before
    fun clean() {
        folder.listFiles()?.forEach { it.delete() }
        context.deleteDatabase("olbyine_native.db")
    }

    private fun audio(name: String, lyrics: String?): File {
        fun le(value: Int) = byteArrayOf(value.toByte(), (value shr 8).toByte(), (value shr 16).toByte(), (value shr 24).toByte())
        fun block(type: Int, last: Boolean, body: ByteArray) =
            byteArrayOf((type or if (last) 0x80 else 0).toByte(), (body.size shr 16).toByte(), (body.size shr 8).toByte(), body.size.toByte()) + body
        val info = ByteArray(34).also {
            it[0] = 0x10; it[2] = 0x10
            // 44.1 kHz、双声道、16 位、10 秒
            it[10] = 0x0A; it[11] = 0xC4.toByte(); it[12] = 0x42; it[13] = 0xF0.toByte()
            it[14] = 0; it[15] = 0x06; it[16] = 0xBA.toByte(); it[17] = 0xA8.toByte()
        }
        val comments = listOfNotNull("TITLE=$name", "ARTIST=歌手", "ALBUM=专辑", lyrics?.let { "LYRICS=$it" }).map { it.toByteArray() }
        val tags = ByteArrayOutputStream().apply {
            write(le(0)); write(le(comments.size)); comments.forEach { write(le(it.size)); write(it) }
        }.toByteArray()
        return File(folder, "$name.flac").apply { writeBytes("fLaC".toByteArray() + block(0, false, info) + block(4, true, tags)) }
    }

    private fun repository() = MusicLibraryRepository(context)

    private suspend fun MusicLibraryRepository.import(file: File, lrc: File?): Track {
        val item = WebDavAudio(WebDavEntry("file://" + file.path, file.name, false, file.length(), "audio/flac", 0L), "folder", "music", lrc?.let { "file://" + it.path })
        val report = importWebDav({ listOf(item) }, ImportOptions(minDurationMs = 0, skipDuplicates = false))
        assertEquals(report.errors.toString(), 1, report.imported)
        return tracks.value.single { it.displayName == file.name }
    }

    private fun lrc(name: String) = File(folder, "$name.lrc").apply { writeText(beside) }

    @Test
    fun importPrefersEmbeddedAndFallsBackToFile() = runBlocking {
        val library = repository()
        val both = library.import(audio("两份都有", inside), lrc("两份都有"))
        assertEquals("embedded", both.lyricsSource)
        assertEquals(inside, library.lyricsText(both.id)?.lines)
        val only = library.import(audio("只有文件", null), lrc("只有文件"))
        assertEquals("local", only.lyricsSource)
        assertEquals(beside, library.lyricsText(only.id)?.lines)
    }

    @Test
    fun switchesBetweenAllLyricsAndBack() = runBlocking {
        val library = repository()
        val id = library.import(audio("切换", inside), lrc("切换")).id
        fun picked() = library.tracks.value.single { it.id == id }.lyricsSource
        var choices = library.lyricChoices(id)
        assertEquals(listOf("音频内嵌歌词" to true, "同文件夹的 .lrc 歌词" to false), choices.map { it.label to it.selected })

        assertTrue(library.useLyrics(id, choices[1].key))
        assertEquals(beside, library.lyricsText(id)?.lines)
        assertEquals(listOf(false, true), library.lyricChoices(id).map { it.selected })

        library.storeLyrics(id, StoredLyrics(lyrics = "[00:01.00]在线", wordLyrics = "[00:01.00]<00:01.00>在<00:02.00>线", source = "qqmusic", format = "lrc"))
        choices = library.lyricChoices(id)
        assertEquals("other", choices.single { it.selected }.key)

        assertTrue(library.useLyrics(id, "embedded"))
        assertEquals("embedded", picked())
        assertNull(library.lyricsText(id)?.words)
        assertEquals("qqmusic", library.lyricChoices(id).single { it.key == "other" && !it.selected }.label)

        assertTrue(library.useLyrics(id, "other"))
        assertEquals("qqmusic", picked())
        assertEquals("[00:01.00]<00:01.00>在<00:02.00>线", library.lyricsText(id)?.words)
    }

    @Test
    fun oldLibraryReturnsToEmbeddedOnce() = runBlocking {
        val prefs = context.getSharedPreferences("library_repairs", Context.MODE_PRIVATE)
        val before = repository()
        val auto = before.import(audio("自动", inside), lrc("自动")).id
        val manual = before.import(audio("手动", inside), lrc("手动")).id
        withTimeout(20_000) { while (!prefs.getBoolean("embedded_first", false)) delay(50) }
        before.storeLyrics(auto, StoredLyrics(lyrics = beside, source = "local", format = "lrc-line"))
        before.storeLyrics(manual, StoredLyrics(lyrics = "[00:01.00]自己挑的", source = "local", format = "lrc-line"))
        prefs.edit().putBoolean("embedded_first", false).commit()

        val after = repository()
        withTimeout(20_000) { while (!prefs.getBoolean("embedded_first", false)) delay(50) }
        assertEquals(inside, after.lyricsText(auto)?.lines)
        assertEquals("[00:01.00]自己挑的", after.lyricsText(manual)?.lines)
    }

    @Test
    fun adoptsLocalLyricsBeforeGoingOnline() = runBlocking {
        val library = repository()
        val file = audio("后来加的", null)
        val track = library.import(file, null)
        assertTrue(!library.adoptLocalLyrics(track))
        lrc("后来加的")
        assertTrue(library.adoptLocalLyrics(track))
        assertEquals(beside, library.lyricsText(track.id)?.lines)
    }
}
