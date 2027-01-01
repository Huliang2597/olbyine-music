package com.olbyine.music.ui

import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.cancelAndJoin
import java.util.concurrent.atomic.AtomicInteger
import com.olbyine.music.data.SongLanguage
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
    /** 网易云给歌曲打的标记，不知道时是 0 */
    val mark: Long = 0L,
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
    mark = mark,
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

    /** 语种：网易云百科核对过的按百科，没核对过的先猜 */
    fun language(song: FilterSong): String = SongLanguages.of(song.key)?.let(SongLanguage::pick) ?: guess(song).name

    // 从歌词里判断要逐字数，同一份歌词只算一次
    private val fromLyrics = java.util.concurrent.ConcurrentHashMap<String, Pair<Int, SongLanguage.Guess>>()

    fun guess(song: FilterSong): SongLanguage.Guess {
        if (song.lyrics.isBlank()) return SongLanguage.guess(song.title, song.artists, "", song.mark, song.instrumental)
        val stamp = 31 * song.lyrics.hashCode() + song.title.hashCode() + if (song.instrumental) 1 else 0
        fromLyrics[song.key]?.takeIf { it.first == stamp }?.let { return it.second }
        return SongLanguage.guess(song.title, song.artists, song.lyrics, song.mark, song.instrumental).also { fromLyrics[song.key] = stamp to it }
    }

    /** 还说不准语种、要到百科核对的歌；给了语种就只挑可能是它的，看着最像的排前面 */
    fun unchecked(songs: List<FilterSong>, language: String? = null): List<FilterSong> {
        val open = SongLanguages.missing(songs).map { it to guess(it) }
            .filter { (_, guess) -> guess.sure != SongLanguage.Sure.CERTAIN && (language == null || guess.couldBe(language)) }
        return open.sortedBy { (_, guess) -> guess.name != language }.map { it.first }
    }
}

/** 曲风或语种读到新的就会变；带着筛选条件重新打开页面时，把存下来的先读进来 */
@Composable
internal fun rememberFilterRevision(filter: String?): Int {
    val context = LocalContext.current
    remember(context, filter != null) {
        if (filter != null) {
            SongGenres.init(context)
            SongLanguages.init(context)
        }
    }
    return SongGenres.revision + SongLanguages.revision
}

/** 曲风，比如「流行」「摇滚」 */
internal object SongGenres : SongWikiStore("song_genres.json", 25, { client, id -> client.songGenres(id) })

/** 百科里标的语种 */
internal object SongLanguages : SongWikiStore("song_languages.json", 10, { client, id -> client.songLanguages(id) })

/**
 * 从网易云音乐百科逐首读取的信息，存在本地文件里，读过的歌下次直接用。
 * 本地歌先按「歌名 + 歌手」在网易云搜到对应歌曲再读。
 */
internal abstract class SongWikiStore(
    private val fileName: String,
    /** 每读几首让界面更新一次 */
    private val batch: Int,
    private val read: suspend (com.olbyine.music.data.NeteaseClient, Long) -> List<String>,
) {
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
        val target = File(context.applicationContext.filesDir, fileName)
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

    /** [restart]：正在读的停下来，改读这一批 */
    fun fetch(context: Context, songs: List<FilterSong>, restart: Boolean = false) {
        init(context)
        if (running() && !restart) return
        val app = context.applicationContext as? com.olbyine.music.OlbyineApplication ?: return
        val todo = missing(songs)
        if (todo.isEmpty()) return
        val previous = job
        job = app.appScope.launch {
            previous?.cancelAndJoin()
            val done = AtomicInteger()
            // 一直失败多半是断网了，别把剩下的都试一遍
            val failures = AtomicInteger()
            progress = 0 to todo.size
            try {
                val gate = Semaphore(3)
                kotlinx.coroutines.coroutineScope {
                    todo.forEach { song ->
                        launch {
                            gate.withPermit {
                                if (failures.get() >= MAX_FAILURES) return@withPermit
                                val found = runCatching { resolve(app.netease, song) }.getOrNull()
                                coroutineContext.ensureActive()
                                // 读失败（网络问题）的不记，下次还会再读；百科里确实没有的记成空
                                if (found != null) {
                                    failures.set(0)
                                    cache?.set(song.key, found)
                                } else failures.incrementAndGet()
                                val count = done.incrementAndGet()
                                progress = count to todo.size
                                if (count % batch == 0) {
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
        return read(client, id)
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

    private companion object {
        const val MAX_FAILURES = 8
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
    remember(context) {
        SongGenres.init(context)
        SongLanguages.init(context)
    }
    val artists = remember(songs) {
        songs.flatMap { it.artists }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.map { it.key }
    }
    val languageRevision = SongLanguages.revision
    val languages = remember(songs, languageRevision) {
        val present = songs.map(PlaylistFilter::language).groupingBy { it }.eachCount()
        // 百科里还有法语、西班牙语这些，有就跟在常见的后面
        val rare = (present.keys - PlaylistFilter.Languages.toSet()).sortedByDescending { present[it] }
        val (last, common) = PlaylistFilter.Languages.partition { it == SongLanguage.INSTRUMENTAL || it == SongLanguage.OTHER }
        (common + rare + last).filter { (present[it] ?: 0) > 0 }
    }
    val unchecked = remember(songs, languageRevision) { PlaylistFilter.unchecked(songs).size }
    val checking = SongLanguages.progress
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
            Modifier.fillMaxWidth().pageVerticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("筛选歌曲", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = titleWeight(FontWeight.Bold))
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
                FilterSection(
                    "语种",
                    note = when {
                        checking != null -> "正在核对语种 ${checking.first} / ${checking.second}，列表会跟着更新"
                        unchecked > 0 -> "有 $unchecked 首的语种还没核对，选中后会按网易云百科的标注核对"
                        else -> null
                    },
                ) {
                    languages.forEach { lang ->
                        PickerChip(lang, current == "lang:$lang") {
                            if (current != "lang:$lang") {
                                val todo = PlaylistFilter.unchecked(songs, lang)
                                if (todo.isNotEmpty()) {
                                    SongLanguages.fetch(context, todo, restart = true)
                                    notice(context, "正在核对 ${todo.size} 首歌的语种，列表会跟着更新")
                                }
                            }
                            pick("lang:$lang")
                        }
                    }
                    if (checking != null) {
                        PickerChip("停止核对", false) { SongLanguages.stop() }
                    } else if (unchecked > 0) {
                        PickerChip("核对语种（$unchecked 首）", false) { SongLanguages.fetch(context, PlaylistFilter.unchecked(songs)) }
                    }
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
