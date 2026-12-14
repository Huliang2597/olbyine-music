package com.olbyine.music.ui

import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.NeteaseSong
import com.olbyine.music.data.Track
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 筛选用的歌曲信息，本地歌和网易云歌都转成这个。 */
internal data class FilterSong(
    val key: String,
    val title: String,
    val artists: List<String>,
    val instrumental: Boolean = false,
    val lyrics: String = "",
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L,
    /** 网易云歌曲 id；本地歌为 null，读曲风时按歌名歌手去网易云搜。 */
    val ncmId: Long? = null,
)

internal fun Track.filterSong(): FilterSong = FilterSong(
    key = id,
    title = title,
    artists = PlaylistFilter.splitArtists(artist),
    instrumental = lyricsInstrumental,
    lyrics = lyrics.orEmpty(),
    playCount = playCount,
    lastPlayedAt = lastPlayedAt,
    ncmId = id.takeIf { it.startsWith("ncm:") }?.removePrefix("ncm:")?.toLongOrNull(),
)

internal fun NeteaseSong.filterSong(): FilterSong = FilterSong(
    key = "ncm:$id",
    title = title,
    artists = artists.filter { it.isNotBlank() },
    ncmId = id,
)

/**
 * 歌单筛选：按歌手、语种、曲风、最近常听。筛选条件编码成字符串，方便 rememberSaveable：
 * "artist:名字"、"lang:日语"、"genre:流行"、"recent:week"、"recent:most"。
 */
internal object PlaylistFilter {
    val Languages = listOf("国语", "英语", "日语", "韩语", "粤语", "俄语", "纯音乐", "其他")
    private const val WEEK_MS = 7L * 24 * 60 * 60 * 1000

    fun label(filter: String): String = when {
        filter.startsWith("artist:") -> filter.removePrefix("artist:")
        filter.startsWith("lang:") -> filter.removePrefix("lang:")
        filter.startsWith("genre:") -> filter.removePrefix("genre:")
        filter == "recent:week" -> "最近一周常听"
        filter == "recent:most" -> "最常听"
        else -> filter
    }

    fun apply(tracks: List<Track>, filter: String?): List<Track> = apply(tracks, filter) { it.filterSong() }

    fun <T> apply(items: List<T>, filter: String?, of: (T) -> FilterSong): List<T> {
        if (filter.isNullOrBlank()) return items
        return when {
            filter.startsWith("artist:") -> {
                val name = filter.removePrefix("artist:")
                items.filter { name in of(it).artists }
            }
            filter.startsWith("lang:") -> {
                val lang = filter.removePrefix("lang:")
                items.filter { language(of(it)) == lang }
            }
            filter.startsWith("genre:") -> {
                val genre = filter.removePrefix("genre:")
                items.filter { SongGenres.of(of(it).key)?.contains(genre) == true }
            }
            filter == "recent:week" -> {
                val since = System.currentTimeMillis() - WEEK_MS
                items.filter { of(it).lastPlayedAt >= since }.sortedByDescending { of(it).playCount }
            }
            filter == "recent:most" -> items.filter { of(it).playCount > 0 }.sortedByDescending { of(it).playCount }
            else -> items
        }
    }

    fun splitArtists(raw: String): List<String> =
        raw.split(" / ", "/", "、", ";", "&", "，", ",", " feat. ", " ft. ")
            .map { it.trim() }.filter { it.isNotBlank() && it != "未知艺术家" }

    /** 按歌名、歌手里的文字粗略判断语种（粤语分不出来时算国语）。 */
    fun language(song: FilterSong): String {
        if (song.instrumental) return "纯音乐"
        val text = song.title + " " + song.artists.joinToString(" ")
        var han = 0
        var kana = 0
        var hangul = 0
        var latin = 0
        var cyrillic = 0
        for (c in text) {
            when (Character.UnicodeBlock.of(c)) {
                Character.UnicodeBlock.HIRAGANA, Character.UnicodeBlock.KATAKANA, Character.UnicodeBlock.KATAKANA_PHONETIC_EXTENSIONS -> kana++
                Character.UnicodeBlock.HANGUL_SYLLABLES, Character.UnicodeBlock.HANGUL_JAMO, Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO -> hangul++
                Character.UnicodeBlock.CYRILLIC -> cyrillic++
                Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS, Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A -> han++
                Character.UnicodeBlock.BASIC_LATIN, Character.UnicodeBlock.LATIN_1_SUPPLEMENT -> if (c.isLetter()) latin++
                else -> Unit
            }
        }
        return when {
            kana > 0 -> "日语"
            hangul > 0 -> "韩语"
            cyrillic > 0 -> "俄语"
            han > 0 && CANTONESE.any { it in song.lyrics } -> "粤语"
            han > 0 -> "国语"
            latin > 0 -> "英语"
            else -> "其他"
        }
    }

    // 粤语歌词里常见、普通话里很少用的字
    private val CANTONESE = listOf("佢", "嘅", "咗", "唔", "冇", "喺", "嚟", "啲", "乜", "咁", "睇", "攰")
}

/**
 * 曲风：从网易云音乐百科读取，存在本地文件里，读过的歌下次直接用。
 * 本地歌先按「歌名 + 歌手」在网易云搜到对应歌曲再读。
 */
internal object SongGenres {
    private var cache: MutableMap<String, List<String>>? = null
    private var file: File? = null
    private var job: Job? = null

    /** 缓存变化时加一，让界面重新统计。 */
    var revision by mutableIntStateOf(0)
        private set

    /** 读取进度（已处理 / 总数），没在读时为 null。 */
    var progress by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    @Synchronized
    fun init(context: Context) {
        if (cache != null) return
        val target = File(context.applicationContext.filesDir, "song_genres.json")
        file = target
        val loaded = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
        runCatching {
            if (target.exists()) {
                val json = JSONObject(target.readText())
                json.keys().forEach { key ->
                    val array = json.optJSONArray(key) ?: return@forEach
                    loaded[key] = (0 until array.length()).map(array::optString).filter { it.isNotBlank() }
                }
            }
        }
        cache = loaded
    }

    fun of(key: String): List<String>? {
        revision
        return cache?.get(key)
    }

    fun missing(songs: List<FilterSong>): List<FilterSong> {
        val known = cache ?: return songs
        return songs.filter { it.key !in known }.distinctBy { it.key }
    }

    fun running(): Boolean = job?.isActive == true

    fun stop() {
        job?.cancel()
    }

    fun fetch(context: Context, songs: List<FilterSong>) {
        init(context)
        if (running()) return
        val app = context.applicationContext as? com.olbyine.music.OlbyineApplication ?: return
        val todo = missing(songs)
        if (todo.isEmpty()) return
        job = app.appScope.launch {
            var done = 0
            progress = 0 to todo.size
            try {
                val gate = Semaphore(3)
                kotlinx.coroutines.coroutineScope {
                    todo.forEach { song ->
                        launch {
                            gate.withPermit {
                                val genres = runCatching { resolve(app.netease, song) }.getOrNull()
                                // 读失败（网络问题）的不记，下次还会再读；确实没有曲风的记成空
                                if (genres != null) cache?.set(song.key, genres)
                                done++
                                progress = done to todo.size
                                if (done % 25 == 0) {
                                    save()
                                    revision++
                                }
                            }
                        }
                    }
                }
            } finally {
                save()
                revision++
                progress = null
            }
        }
    }

    private suspend fun resolve(client: com.olbyine.music.data.NeteaseClient, song: FilterSong): List<String> {
        val id = song.ncmId ?: run {
            val keyword = (song.title + " " + song.artists.firstOrNull().orEmpty()).trim()
            val found = client.search(keyword, 1).songs
            val norm: (String) -> String = { it.lowercase().replace(Regex("\\s+|[（(].*?[)）]"), "") }
            found.firstOrNull { norm(it.title) == norm(song.title) && (song.artists.isEmpty() || it.artists.any { a -> song.artists.any { b -> norm(a) == norm(b) } }) }
                ?.id
                ?: found.firstOrNull { norm(it.title) == norm(song.title) }?.id
                ?: return emptyList()
        }
        return client.songGenres(id)
    }

    private suspend fun save() {
        val target = file ?: return
        val snapshot = cache?.toMap() ?: return
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val json = JSONObject()
                snapshot.forEach { (key, value) -> json.put(key, JSONArray(value)) }
                val temporary = File(target.parentFile, target.name + ".part")
                temporary.writeText(json.toString())
                temporary.renameTo(target)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun PlaylistFilterSheet(
    songs: List<FilterSong>,
    current: String?,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    remember(context) { SongGenres.init(context) }
    val artists = remember(songs) {
        songs.flatMap { it.artists }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.map { it.key }
    }
    val languages = remember(songs) {
        val present = songs.map(PlaylistFilter::language).groupingBy { it }.eachCount()
        PlaylistFilter.Languages.filter { (present[it] ?: 0) > 0 }
    }
    val revision = SongGenres.revision
    val genres = remember(songs, revision) {
        songs.flatMap { SongGenres.of(it.key).orEmpty() }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.map { it.key }
    }
    val unread = remember(songs, revision) { SongGenres.missing(songs).size }
    val progress = SongGenres.progress
    val hasRecent = remember(songs) { songs.any { it.playCount > 0 } }
    var allArtists by remember { mutableStateOf(false) }
    var allGenres by remember { mutableStateOf(false) }
    val pick: (String) -> Unit = { value -> onPick(if (value == current) null else value) }
    GlassBottomSheet(onDismissRequest = onDismiss, protectContentScroll = true) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("筛选歌曲", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (current != null) GlassTextButton(onClick = { onPick(null) }) { Text("清除筛选") }
            }
            if (artists.isNotEmpty()) {
                FilterSection("歌手", expandable = artists.size > 6, expanded = allArtists, onToggle = { allArtists = !allArtists }) {
                    (if (allArtists) artists else artists.take(6)).forEach { name ->
                        PickerChip(name, current == "artist:$name") { pick("artist:$name") }
                    }
                }
            }
            if (languages.isNotEmpty()) {
                FilterSection("语种") {
                    languages.forEach { lang -> PickerChip(lang, current == "lang:$lang") { pick("lang:$lang") } }
                }
            }
            if (songs.isNotEmpty()) {
                FilterSection(
                    "曲风",
                    expandable = genres.size > 8,
                    expanded = allGenres,
                    onToggle = { allGenres = !allGenres },
                    note = when {
                        progress != null -> "正在从网易云百科读取曲风 ${progress.first} / ${progress.second}"
                        unread > 0 && genres.isEmpty() -> "曲风来自网易云音乐百科，还没读取过"
                        unread > 0 -> "还有 $unread 首没读取曲风"
                        genres.isEmpty() -> "网易云百科里没有这些歌的曲风"
                        else -> null
                    },
                ) {
                    (if (allGenres) genres else genres.take(8)).forEach { genre ->
                        PickerChip(genre, current == "genre:$genre") { pick("genre:$genre") }
                    }
                    if (progress != null) {
                        PickerChip("停止读取", false) { SongGenres.stop() }
                    } else if (unread > 0) {
                        PickerChip(if (genres.isEmpty()) "读取曲风（$unread 首）" else "继续读取", false) { SongGenres.fetch(context, songs) }
                    }
                }
            }
            if (hasRecent) {
                FilterSection("最近常听") {
                    PickerChip("最近一周常听", current == "recent:week") { pick("recent:week") }
                    PickerChip("最常听", current == "recent:most") { pick("recent:most") }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterSection(
    title: String,
    expandable: Boolean = false,
    expanded: Boolean = false,
    onToggle: () -> Unit = {},
    note: String? = null,
    chips: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        if (expandable) {
            // 箭头随展开状态转半圈，下面的标签区域高度跟着平滑变化
            val turn by androidx.compose.animation.core.animateFloatAsState(
                if (expanded) 180f else 0f,
                androidx.compose.animation.core.spring(dampingRatio = .78f, stiffness = 420f),
                label = "filter-arrow",
            )
            GhostIconButton(
                Icons.Rounded.KeyboardArrowDown,
                if (expanded) "收起" else "展开全部",
                onToggle,
                Modifier.graphicsLayer { rotationZ = turn },
                size = 36.dp,
                iconSize = 22.dp,
            )
        }
    }
    if (note != null) {
        Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            StyledIcon(Icons.Rounded.AutoAwesome, null, Modifier.padding(end = 6.dp).size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    FlowRow(
        Modifier.fillMaxWidth().animateContentSize(androidx.compose.animation.core.spring(dampingRatio = .9f, stiffness = 380f)),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { chips() }
}
