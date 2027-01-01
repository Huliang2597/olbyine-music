package com.olbyine.music.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.olbyine.music.OlbyineApplication
import com.olbyine.music.data.LyricChoice
import kotlinx.coroutines.launch

/** 歌词菜单最上面几项：在音频内嵌、同文件夹的歌词文件和在线匹配的歌词之间切换 */
@Composable
internal fun LyricChoiceItems(trackId: String?, close: () -> Unit) {
    val app = OlbyineApplication.instance ?: return
    val library = app.musicLibrary
    val revision by library.lyricsRevision.collectAsState()
    var choices by remember(trackId) { mutableStateOf<List<LyricChoice>>(emptyList()) }
    LaunchedEffect(trackId, revision) { choices = trackId?.let { library.lyricChoices(it) }.orEmpty() }
    if (trackId == null || choices.isEmpty()) return
    choices.forEach { choice ->
        GlassMenuItem(
            if (choice.key == "other") otherLyricsLabel(choice.label) else choice.label,
            {
                close()
                if (!choice.selected) app.appScope.launch { library.useLyrics(trackId, choice.key) }
            },
            icon = when {
                choice.key == "embedded" -> Icons.Rounded.Audiotrack
                choice.key == "other" -> Icons.Rounded.CloudDownload
                else -> Icons.Rounded.Folder
            },
            selected = choice.selected,
            checkAtEnd = true,
        )
    }
    MenuDivider()
}

private fun otherLyricsLabel(source: String): String = when (source) {
    "", "local" -> "手动导入的歌词"
    else -> source.split('+').joinToString(" + ", transform = ::candidateSourceLabel) + "歌词"
}
