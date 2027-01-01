package com.olbyine.music.ui

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.olbyine.music.data.ThemeMode
import com.olbyine.music.data.Track
import com.olbyine.music.data.UiStyle
import com.olbyine.music.data.tags.SourceEdit
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** 四种界面风格下「编辑歌曲信息」都能打开，写入按钮点了有反应 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TrackEditDialogTest {
    private val track = Track(
        id = "1", uri = "content://a/b.flac", title = "歌名", artist = "歌手", album = "专辑", durationMs = 1000, displayName = "歌手 - 歌名.flac",
        mimeType = null, sizeBytes = 1, coverPath = null, lyrics = null, wordLyrics = null, translationLyrics = null, romanLyrics = null,
        lyricsSource = null, lyricsFormat = null, lyricsConfidence = null, lyricsInstrumental = false, lyricsLookupAt = 0, lyricsLookupStatus = null,
        favorite = false, addedAt = 0,
    )

    private fun settle(ms: Long = 1500) = repeat(3) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms / 3)) }

    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()

    private fun nodes(): List<SemanticsNode> {
        val roots = org.robolectric.shadows.ShadowDialog.getShownDialogs().filter { it.isShowing }.map { it.window!!.decorView }
        fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
        return roots.flatMap(::views).filterIsInstance<androidx.compose.ui.node.RootForTest>().flatMap { all(it.semanticsOwner.rootSemanticsNode) }
    }

    private fun texts() = nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }

    private fun click(text: String) {
        val node = nodes().first { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text } && node.config.getOrNull(SemanticsActions.OnClick) != null }
        node.config[SemanticsActions.OnClick].action!!.invoke()
        settle()
    }

    private fun open(style: UiStyle, song: Track, editor: TrackEditor, onDismiss: () -> Unit = {}) = Robolectric.buildActivity(ComponentActivity::class.java).setup().also { controller ->
        controller.get().setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        controller.get().setContent {
            OlbyineTheme(ThemeMode.LIGHT, null, false, style) { TrackEditDialog(song, editor, onDismiss) }
        }
        settle()
    }

    @Test
    fun theDialogWorksInEveryStyle() {
        for (style in UiStyle.entries) {
            var saved: List<String>? = null
            val answer = CompletableDeferred<SourceEdit>()
            var closed = 0
            val editor = TrackEditor({ ByteArray(0) }, { _, title, artist, album, _ -> saved = listOf(title, artist, album) }, { _, _, _, _, _ -> answer.await() }, { _, _ -> true })
            val activity = open(style, track, editor) { closed++ }
            assertTrue("$style ${texts()}", texts().containsAll(listOf("更换封面", "写入源文件", "保存", "取消")))
            click("写入源文件")
            assertTrue("$style ${texts()}", "正在写入…" in texts())
            answer.complete(SourceEdit.Failed("系统不让修改这个位置的文件"))
            settle()
            assertTrue("$style ${texts()}", "系统不让修改这个位置的文件" in texts() && "写入源文件" in texts())
            assertEquals(0, closed)
            click("保存")
            assertEquals(listOf("歌名", "歌手", "专辑"), saved)
            assertEquals(1, closed)
            activity.pause().stop().destroy()
        }
        finishedWriteClosesAndBlockedSongSaysWhy()
    }

    /** 和上面放在一个测试里：换一个测试之后，Compose 的主线程调度器在同一进程里就不走了 */
    private fun finishedWriteClosesAndBlockedSongSaysWhy() {
        var closed = 0
        val editor = TrackEditor({ ByteArray(0) }, { _, _, _, _, _ -> }, { _, _, _, _, _ -> SourceEdit.Done }, { _, _ -> true })
        val first = open(UiStyle.IOS, track, editor) { closed++ }
        click("写入源文件")
        assertEquals(1, closed)
        first.pause().stop().destroy()
        val second = open(UiStyle.IOS, track.copy(uri = "https://a/b.flac"), editor)
        assertNotNull(texts().firstOrNull { "网盘" in it })
        second.pause().stop().destroy()
    }
}
