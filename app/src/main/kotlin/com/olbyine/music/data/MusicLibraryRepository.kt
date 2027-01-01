package com.olbyine.music.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import com.olbyine.music.data.tags.SourceAccess
import com.olbyine.music.data.tags.SourceEdit
import com.olbyine.music.data.tags.SourceFile
import com.olbyine.music.data.tags.SourceFileWriter
import com.olbyine.music.data.tags.SourceFiles
import com.olbyine.music.data.tags.SourceTagEditor
import com.olbyine.music.data.tags.TagChange
import com.olbyine.music.data.tags.TagEditException
import com.olbyine.music.data.tags.sourceEditObstacle
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.Locale
import java.util.UUID

class MusicLibraryRepository(private val context: Context) {
    private val helper = MusicDatabase(context)
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _tracks = MutableStateFlow<List<Track>>(emptyList())
    val tracks: StateFlow<List<Track>> = _tracks.asStateFlow()
    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()
    private val _streamedTracks = MutableStateFlow<List<Track>>(emptyList())
    val streamedTracks: StateFlow<List<Track>> = _streamedTracks.asStateFlow()
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()
    private val _lyricsRevision = MutableStateFlow(0L)
    val lyricsRevision: StateFlow<Long> = _lyricsRevision.asStateFlow()
    private val _importProgress = MutableStateFlow<ImportProgress?>(null)
    val importProgress: StateFlow<ImportProgress?> = _importProgress.asStateFlow()
    private val _composerScanDone = MutableStateFlow(false)
    val composerScanDone: StateFlow<Boolean> = _composerScanDone.asStateFlow()

    init {
        scope.launch {
            mutex.withLock {
                migrateRecoveredAudioIfNeeded()
                refreshLocked()
                _loaded.value = true
            }
            runCatching { rescanTags(onlyMissing = true) }
            runCatching { repairMisreadTags() }
            runCatching { repairFfmpegTracks() }
            runCatching { repairMissingDurations() }
            runCatching { repairSyllableLyrics() }
            runCatching { preferEmbedded() }
            runCatching { backfillComposers() }
            _composerScanDone.value = true
        }
    }

    suspend fun importAudio(uris: List<Uri>, options: ImportOptions = ImportOptions()): ImportReport = withContext(Dispatchers.IO) {
        val unique = uris.distinct()
        val cueUris = unique.filter { displayName(it).endsWith(".cue", ignoreCase = true) }
        val audioUris = unique.filter { !displayName(it).endsWith(".cue", ignoreCase = true) }
        val candidates = mutableListOf<ImportCandidate>()
        val consumed = mutableSetOf<String>()
        for (cueUri in cueUris) {
            val sheet = readCueUri(cueUri) ?: continue
            if (sheet.tracks.isEmpty()) continue
            val targetName = sheet.tracks.firstNotNullOfOrNull { it.fileName }
            val audio = audioUris.firstOrNull { targetName != null && displayName(it).equals(targetName, ignoreCase = true) }
                ?: audioUris.firstOrNull { isSupportedAudio(displayName(it), context.contentResolver.getType(it)) }
                ?: continue
            val total = audioDurationMs(audio)
            consumed += audio.toString()
            val name = displayName(audio)
            val size = querySize(audio)
            val mime = context.contentResolver.getType(audio)
            sheet.tracks.forEachIndexed { index, entry ->
                val end = sheet.tracks.getOrNull(index + 1)?.startMs?.takeIf { it > entry.startMs } ?: total
                if (end <= entry.startMs) return@forEachIndexed
                candidates += ImportCandidate(
                    uri = audio,
                    name = name,
                    size = size,
                    mime = mime,
                    folderId = null,
                    folderPath = null,
                    lyricUri = null,
                    persist = true,
                    cueIndex = entry.number.takeIf { it > 0 } ?: (index + 1),
                    cueTitle = entry.title,
                    cueArtist = entry.performer ?: sheet.performer,
                    cueAlbum = sheet.title,
                    cueTrackNumber = entry.number.takeIf { it > 0 } ?: (index + 1),
                    cueStartMs = entry.startMs,
                    cueEndMs = end,
                )
            }
        }
        audioUris.filter { it.toString() !in consumed }.forEach { uri ->
            val name = displayName(uri)
            val size = querySize(uri)
            val mime = context.contentResolver.getType(uri)
            if (isIsoName(name)) {
                candidates += sacdCandidates(uri, name, size, mime, null, null, persist = true)
            } else {
                candidates += ImportCandidate(uri, name, size, mime, null, null, null, persist = true)
            }
        }
        runImport(candidates, options)
    }

    var remoteHeaders: (String) -> Map<String, String> = { emptyMap() }

    /** 正在读的这首网络歌曲；读标签的整个过程都在同一个线程里 */
    private val remoteAudio = ThreadLocal<RemoteAudio>()

    private fun isWebUri(uri: Uri) = uri.scheme == "http" || uri.scheme == "https"

    private fun canReadDirectly(uri: Uri) = uri.scheme == "content" || uri.scheme == "file" || remoteAudio.get() != null

    private fun openAudio(uri: Uri): java.io.InputStream? = remoteAudio.get()?.stream() ?: context.contentResolver.openInputStream(uri)

    suspend fun importWebDav(
        scan: suspend (onFound: (Int) -> Unit) -> List<WebDavAudio>,
        options: ImportOptions = ImportOptions(),
    ): ImportReport = withContext(Dispatchers.IO) {
        _importProgress.value = ImportProgress(0, 0, "正在扫描 WebDAV 文件夹…")
        val items = try {
            scan { found -> _importProgress.value = ImportProgress(0, found, "正在扫描 WebDAV 文件夹…") }
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            _importProgress.value = null
            return@withContext ImportReport(0, 0, listOf(error.message ?: "无法访问 WebDAV 服务器"))
        }
        if (items.isEmpty()) {
            _importProgress.value = null
            return@withContext ImportReport(0, 0, listOf("这个文件夹里没有可导入的音乐"))
        }
        val candidates = items.flatMap { item ->
            val uri = Uri.parse(item.entry.url)
            if (isIsoName(item.entry.name)) {
                val tracks = runCatching {
                    withRemote(uri) { sacdCandidates(uri, item.entry.name, item.entry.size, item.entry.contentType, item.folderId, item.folderPath, persist = false) }
                }.getOrDefault(emptyList())
                if (tracks.isNotEmpty()) return@flatMap tracks
            }
            listOf(ImportCandidate(
                uri = uri,
                name = item.entry.name,
                size = item.entry.size,
                mime = item.entry.contentType,
                folderId = item.folderId,
                folderPath = item.folderPath,
                lyricUri = item.lyricUrl?.let(Uri::parse),
                persist = false,
            ))
        }
        runImport(candidates, options)
    }

    suspend fun importFolder(treeUri: Uri, options: ImportOptions = ImportOptions()): ImportReport = withContext(Dispatchers.IO) {
        SourceFiles.persist(context, treeUri)
        rememberTargets(listOf(ScanTarget(treeUri)))
        _importProgress.value = ImportProgress(0, 0, "正在扫描文件夹…")
        val errors = mutableListOf<String>()
        val candidates = runCatching { listTree(treeUri, errors) }.getOrElse { error ->
            _importProgress.value = null
            return@withContext ImportReport(0, 0, listOf(error.message ?: "无法访问所选文件夹"))
        }
        runImport(candidates, options, errors)
    }

    private val scanMemory by lazy { ScanMemory(File(context.filesDir, "scan_seen.bin")) }

    private val folderPrefs by lazy { context.getSharedPreferences("scan_folders", Context.MODE_PRIVATE) }

    private fun hiddenFolders(): Set<String> = folderPrefs.getStringSet("hidden", emptySet()).orEmpty()

    /**
     * 从扫描列表里去掉一个文件夹。曲库里还有从它导入的歌时，系统授权要留着（不然那些歌就放不了），只是不再显示；
     * 没有歌在用就把授权一起还给系统。
     */
    fun removeFolder(uri: Uri) {
        val key = uri.toString()
        folderPrefs.edit()
            .putStringSet(KEY_WHOLE, folderPrefs.getStringSet(KEY_WHOLE, emptySet()).orEmpty() - key)
            .putStringSet(KEY_PARTS, folderPrefs.getStringSet(KEY_PARTS, emptySet()).orEmpty().filterNot { AutoScanScope.belongsTo(it, key) }.toSet())
            .apply()
        val inUse = tracks.value.any { it.uri.startsWith("$key/document/") } || key in DownloadLocation.usedTrees(context)
        if (inUse) {
            folderPrefs.edit().putStringSet("hidden", hiddenFolders() + key).apply()
        } else {
            runCatching { context.contentResolver.releasePersistableUriPermission(uri, SourceFiles.READ_WRITE) }
            folderPrefs.edit().putStringSet("hidden", hiddenFolders() - key).apply()
        }
    }

    fun grantedFolders(): List<ScanFolder> = context.contentResolver.persistedUriPermissions
        .filter { it.isReadPermission && runCatching { DocumentsContract.isTreeUri(it.uri) }.getOrDefault(false) }
        .filter { it.uri.toString() !in hiddenFolders() }
        .sortedByDescending { it.persistedTime }
        .map { ScanFolder(it.uri, folderLabel(it.uri)) }
        .distinctBy { it.uri.toString() }

    fun grantFolder(uri: Uri) {
        folderPrefs.edit().putStringSet("hidden", hiddenFolders() - uri.toString()).apply()
        SourceFiles.persist(context, uri)
    }

    private fun folderLabel(uri: Uri): String = treeLabel(context, uri)

    /** 记下每个文件夹是整个扫的，还是只挑了几个子文件夹，启动时自动扫描按同样的范围来 */
    private fun rememberTargets(targets: List<ScanTarget>) {
        val next = AutoScanScope.remember(
            wholes = folderPrefs.getStringSet(KEY_WHOLE, emptySet()).orEmpty(),
            parts = folderPrefs.getStringSet(KEY_PARTS, emptySet()).orEmpty(),
            picked = targets.map { AutoScanScope.Pick(it.treeUri.toString(), it.documentId, it.name.orEmpty()) },
        )
        folderPrefs.edit().putStringSet(KEY_WHOLE, next.wholes).putStringSet(KEY_PARTS, next.parts).apply()
    }

    private fun autoScanTargets(): List<ScanTarget> {
        val wholes = folderPrefs.getStringSet(KEY_WHOLE, emptySet()).orEmpty()
        val parts = folderPrefs.getStringSet(KEY_PARTS, emptySet()).orEmpty()
        return grantedFolders().flatMap { folder ->
            AutoScanScope.targets(folder.uri.toString(), wholes, parts)
                .map { ScanTarget(folder.uri, it.documentId, it.name.ifBlank { folder.name.substringAfterLast('/') }) }
        }
    }

    /**
     * 启动软件时的自动扫描：安静地看一遍扫描列表里的文件夹，只导入没见过的文件。没有新歌就什么也不显示。
     * [onFound] 在真正开始导入前调用，调用方在里面等手动导入结束。
     */
    suspend fun importNewSongs(options: ImportOptions, onFound: suspend (Int) -> Unit): ImportReport = withContext(Dispatchers.IO) {
        val nothing = ImportReport(0, 0, emptyList())
        val found = autoScanTargets().flatMap { target ->
            runCatching { listTree(target.treeUri, mutableListOf(), target.documentId, target.name, quiet = true) }.getOrDefault(emptyList())
        }
        if (found.isEmpty()) return@withContext nothing
        val known = mutex.withLock { queryAll() }.mapTo(HashSet()) { it.uri }
        val fresh = found.distinctBy { it.key }.filter { it.key !in known && !scanMemory.has(it.key) }
        if (fresh.isEmpty()) return@withContext nothing
        onFound(fresh.size)
        runImport(fresh, options)
    }

    /** 选作下载位置的文件夹默认不出现在扫描列表里，除非用户另外把它加进去 */
    fun hideFolder(uri: Uri) {
        folderPrefs.edit().putStringSet("hidden", hiddenFolders() + uri.toString()).apply()
    }

    fun isGranted(uri: Uri): Boolean = context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }

    suspend fun subfolders(treeUri: Uri, documentId: String?): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        val parent = documentId ?: DocumentsContract.getTreeDocumentId(treeUri)
        val result = mutableListOf<Pair<String, String>>()
        runCatching {
            context.contentResolver.query(
                DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parent),
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE),
                null, null, null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(1).orEmpty()
                    if (cursor.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR && !name.startsWith(".")) {
                        result += (cursor.getString(0) ?: continue) to name
                    }
                }
            }
        }
        result.sortedBy { it.second.lowercase(Locale.ROOT) }
    }

    suspend fun importFolders(targets: List<ScanTarget>, options: ImportOptions = ImportOptions()): ImportReport = withContext(Dispatchers.IO) {
        targets.forEach { grantFolder(it.treeUri) }
        rememberTargets(targets)
        _importProgress.value = ImportProgress(0, 0, "正在扫描 ${targets.size} 个文件夹…")
        val errors = mutableListOf<String>()
        val candidates = targets.flatMap { target ->
            runCatching { listTree(target.treeUri, errors, target.documentId, target.name) }.getOrElse { error ->
                errors += (target.name ?: "文件夹") + "：" + (error.message ?: "无法访问")
                emptyList()
            }
        }
        if (candidates.isEmpty() && errors.isNotEmpty()) {
            _importProgress.value = null
            return@withContext ImportReport(0, 0, errors)
        }
        runImport(candidates, options, errors)
    }

    private fun listTree(
        treeUri: Uri,
        errors: MutableList<String>,
        startId: String? = null,
        startName: String? = null,
        quiet: Boolean = false,
    ): List<ImportCandidate> {
        val resolver = context.contentResolver
        val rootId = startId ?: DocumentsContract.getTreeDocumentId(treeUri)
        val rootName = startName?.takeIf(String::isNotBlank) ?: DocumentFile.fromTreeUri(context, treeUri)?.name?.takeIf(String::isNotBlank) ?: "文件夹"
        val queue = ArrayDeque<Pair<String, String>>().apply { add(rootId to rootName) }
        val result = mutableListOf<ImportCandidate>()
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
        )
        while (queue.isNotEmpty()) {
            val (documentId, path) = queue.removeFirst()
            val children = mutableListOf<TreeChild>()
            val listed = runCatching {
                resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId), projection, null, null, null)
                    ?.use { cursor ->
                        while (cursor.moveToNext()) {
                            children += TreeChild(
                                id = cursor.getString(0) ?: continue,
                                name = cursor.getString(1).orEmpty(),
                                mime = cursor.getString(2).orEmpty(),
                                size = if (cursor.isNull(3)) 0L else cursor.getLong(3),
                            )
                        }
                    }
            }
            if (listed.isFailure) {
                errors += "$path：${listed.exceptionOrNull()?.message ?: "无法读取文件夹"}"
                continue
            }
            if (children.any { it.name.equals(".nomedia", ignoreCase = true) }) continue
            val folderId = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId).toString()
            val lyrics = children.asSequence()
                .filter { it.mime != DocumentsContract.Document.MIME_TYPE_DIR && isSupportedLyrics(it.name) }
                .sortedBy { lyricPriority(it.name) }
                .groupBy { baseName(it.name).lowercase(Locale.ROOT) }
            val cueAudio = mutableSetOf<String>()
            children.filter { it.mime != DocumentsContract.Document.MIME_TYPE_DIR && it.name.endsWith(".cue", ignoreCase = true) }
                .forEach { cueChild ->
                    val sheet = readCueSheet(treeUri, cueChild) ?: return@forEach
                    if (sheet.tracks.isEmpty()) return@forEach
                    val targetName = sheet.tracks.firstNotNullOfOrNull { it.fileName }
                    val audio = children.firstOrNull {
                        it.mime != DocumentsContract.Document.MIME_TYPE_DIR && targetName != null && it.name.equals(targetName, ignoreCase = true)
                    } ?: children.firstOrNull { it.mime != DocumentsContract.Document.MIME_TYPE_DIR && isSupportedAudio(it.name, it.mime) }
                    ?: return@forEach
                    val audioUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, audio.id)
                    val total = audioDurationMs(audioUri)
                    cueAudio += audio.name.lowercase(Locale.ROOT)
                    sheet.tracks.forEachIndexed { index, entry ->
                        val end = sheet.tracks.getOrNull(index + 1)?.startMs?.takeIf { it > entry.startMs } ?: total
                        if (end <= entry.startMs) return@forEachIndexed
                        result += ImportCandidate(
                            uri = audioUri,
                            name = audio.name,
                            size = audio.size,
                            mime = audio.mime.takeIf(String::isNotBlank),
                            folderId = folderId,
                            folderPath = path,
                            lyricUri = null,
                            persist = false,
                            cueIndex = entry.number.takeIf { it > 0 } ?: (index + 1),
                            cueTitle = entry.title,
                            cueArtist = entry.performer ?: sheet.performer,
                            cueAlbum = sheet.title,
                            cueTrackNumber = entry.number.takeIf { it > 0 } ?: (index + 1),
                            cueStartMs = entry.startMs,
                            cueEndMs = end,
                        )
                    }
                }
            for (child in children) {
                if (child.mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    if (!child.name.startsWith(".")) queue.add(child.id to "$path/${child.name}")
                } else if (isIsoName(child.name)) {
                    result += sacdCandidates(
                        DocumentsContract.buildDocumentUriUsingTree(treeUri, child.id), child.name, child.size,
                        child.mime.takeIf(String::isNotBlank), folderId, path, persist = false,
                    )
                } else if (isSupportedAudio(child.name, child.mime) && child.name.lowercase(Locale.ROOT) !in cueAudio) {
                    result += ImportCandidate(
                        uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, child.id),
                        name = child.name,
                        size = child.size,
                        mime = child.mime.takeIf(String::isNotBlank),
                        folderId = folderId,
                        folderPath = path,
                        lyricUri = lyrics[baseName(child.name).lowercase(Locale.ROOT)]?.firstOrNull()
                            ?.let { DocumentsContract.buildDocumentUriUsingTree(treeUri, it.id) },
                        persist = false,
                    )
                }
            }
            if (!quiet) _importProgress.value = ImportProgress(0, result.size, "正在扫描文件夹…")
        }
        return result
    }

    private fun readCueUri(uri: Uri): CueSheet? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream -> CueSheet.decode(stream.readBytes()) }
    }.getOrNull()

    private fun readCueSheet(treeUri: Uri, child: TreeChild): CueSheet? = runCatching {
        context.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(treeUri, child.id))
            ?.use { stream -> CueSheet.decode(stream.readBytes()) }
    }.getOrNull()

    private fun audioDurationMs(uri: Uri): Long {
        val system = runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } finally {
                retriever.release()
            }
        }.getOrDefault(0L)
        if (system > 0L) return system
        wavFormat(uri)?.durationMs?.takeIf { it > 0L }?.let { return it }
        com.olbyine.music.playback.FfmpegAudio.probe(context, uri)?.durationMs?.takeIf { it > 0L }?.let { return it }
        // APE / DSF / DFF 系统读不出时长，否则 CUE 的最后一轨会被丢掉
        return withRandomReader(uri) { com.olbyine.music.playback.HiResProbe.read(it)?.durationMs } ?: 0L
    }

    /** TTA / TAK / WavPack / WMA / DTS 等系统读不了的格式，用 FFmpeg 读标签、时长和封面 */
    private fun readFfmpegMetadata(uri: Uri, fallbackName: String): Metadata? {
        val probe = com.olbyine.music.playback.FfmpegAudio.probe(context, uri, fallbackName, remoteAudio.get()) ?: return null
        val fromName = parseFileName(fallbackName)
        val (rawTitle, rawArtist, rawAlbum, rawAlbumArtist) = TagCharset.repair(listOf(
            probe.tag("title"),
            probe.tag("artist", "author", "performer"),
            probe.tag("album"),
            probe.tag("album_artist", "album artist", "albumartist"),
        ))
        // 自己读得出来的更准（分得清逐字和逐行），读不出来再用 FFmpeg 给的
        val lyrics = runCatching { readEmbeddedLyrics(uri, fallbackName) }.getOrNull()
            ?: EmbeddedLyrics.richest(probe.tags.filterKeys { "lyric" in it }.values.toList())
        return Metadata(
            title = rawTitle ?: fromName.title.ifBlank { fallbackName.substringBeforeLast('.').ifBlank { "未知歌曲" } },
            artist = rawArtist ?: fromName.artist ?: "未知艺术家",
            album = rawAlbum ?: "未知专辑",
            durationMs = probe.durationMs.coerceAtLeast(0L),
            picture = probe.cover,
            trackNumber = (leadingNumber(probe.tag("track", "tracknumber")) ?: fromName.track ?: 0).coerceIn(0, 9_999),
            discNumber = (leadingNumber(probe.tag("disc", "discnumber")) ?: fromName.disc ?: 0).coerceIn(0, 999),
            year = probe.tag("date", "year", "originaldate")?.let { Regex("\\d{4}").find(it)?.value?.toIntOrNull() } ?: 0,
            albumArtist = rawAlbumArtist,
            composer = probe.tag("composer"),
            sampleRate = probe.sampleRate,
            bitsPerSample = probe.bits,
            bitrate = probe.bitrate,
            hasVideo = false,
            embeddedLyrics = lyrics,
            codecMime = probe.codec.takeIf(String::isNotBlank)?.let { com.olbyine.music.playback.FfmpegAudio.mimeOf(it, probe.format) },
        )
    }

    private fun wavFormat(uri: Uri): WavFormat? =
        withRandomReader(uri) { reader -> WavFormat.read(reader.length) { at, n -> reader.read(at, n) } }

    private fun isWavName(name: String?): Boolean =
        name?.substringAfterLast('.', "")?.lowercase(Locale.ROOT) in setOf("wav", "wave", "bwf", "rf64")

    private fun <T> withRandomReader(uri: Uri, block: (com.olbyine.music.playback.RandomReader) -> T?): T? {
        remoteAudio.get()?.let { remote ->
            return runCatching {
                block(com.olbyine.music.playback.RandomReader(remote.length) { buffer, at -> remote.read(at, buffer.remaining()).also(buffer::put).size })
            }.getOrNull()
        }
        if (uri.scheme != "content" && uri.scheme != "file") return null
        return runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                java.io.FileInputStream(pfd.fileDescriptor).use { stream -> block(com.olbyine.music.playback.RandomReader(stream.channel)) }
            }
        }.getOrNull()
    }

    private fun isIsoName(name: String?): Boolean = name?.substringAfterLast('.', "")?.lowercase(Locale.ROOT) == "iso"

    /** SACD ISO 按曲目拆成多首，和 CUE 分轨一样用 #cue=N 裁剪播放 */
    private fun sacdCandidates(
        uri: Uri,
        name: String,
        size: Long,
        mime: String?,
        folderId: String?,
        folderPath: String?,
        persist: Boolean,
    ): List<ImportCandidate> {
        val disc = withRandomReader(uri) { com.olbyine.music.playback.HiResProbe.sacd(it) } ?: return emptyList()
        return disc.tracks.map { track ->
            val startMs = track.startUs / 1000
            ImportCandidate(
                uri = uri,
                name = name,
                size = size,
                mime = mime,
                folderId = folderId,
                folderPath = folderPath,
                lyricUri = null,
                persist = persist,
                cueIndex = track.number,
                cueTitle = track.title ?: "Track %02d".format(track.number),
                cueArtist = track.performer ?: disc.albumArtist,
                cueAlbum = disc.albumTitle ?: name.substringBeforeLast('.'),
                cueTrackNumber = track.number,
                cueStartMs = startMs,
                cueEndMs = startMs + (track.durationUs / 1000).coerceAtLeast(1L),
            )
        }
    }

    private fun readHiResMetadata(uri: Uri, fallbackName: String): Metadata? {
        val tags = withRandomReader(uri) { com.olbyine.music.playback.HiResProbe.read(it) } ?: return null
        val fromName = parseFileName(fallbackName)
        return Metadata(
            title = tags.title?.takeIf(String::isNotBlank) ?: fromName.title.ifBlank { fallbackName.substringBeforeLast('.') },
            artist = tags.artist?.takeIf(String::isNotBlank) ?: fromName.artist ?: "未知艺术家",
            album = tags.album?.takeIf(String::isNotBlank) ?: "未知专辑",
            durationMs = tags.durationMs,
            picture = tags.picture,
            trackNumber = (tags.track.takeIf { it > 0 } ?: fromName.track ?: 0).coerceIn(0, 9_999),
            discNumber = (tags.disc.takeIf { it > 0 } ?: fromName.disc ?: 0).coerceIn(0, 999),
            year = tags.year,
            albumArtist = tags.albumArtist,
            composer = tags.composer,
            sampleRate = tags.sampleRate,
            bitsPerSample = tags.bits,
            bitrate = 0,
            hasVideo = false,
            embeddedLyrics = runCatching { readEmbeddedLyrics(uri, fallbackName) }.getOrNull(),
        )
    }

    private suspend fun runImport(
        candidates: List<ImportCandidate>,
        options: ImportOptions,
        errors: MutableList<String> = mutableListOf(),
    ): ImportReport {
        var skipped = 0
        var filtered = 0
        val failed = HashSet<String>()
        val importedIds = mutableListOf<String>()
        try {
            val existing = mutex.withLock { queryAll() }
            val known = DuplicateIndex(existing)
            val fresh = mutableListOf<ImportCandidate>()
            for (candidate in candidates.distinctBy { it.key }) {
                val candidateUri = candidate.key
                when {
                    known.hasUri(candidateUri) -> {
                        candidate.folderId?.let { folderId ->
                            mutex.withLock {
                                helper.writableDatabase.update(
                                    TABLE_TRACKS,
                                    ContentValues().apply {
                                        put(COL_FOLDER_ID, folderId)
                                        put(COL_FOLDER_PATH, candidate.folderPath)
                                    },
                                    "$COL_URI = ? AND $COL_FOLDER_ID IS NULL",
                                    arrayOf(candidate.uri.toString()),
                                )
                            }
                        }
                        skipped++
                    }
                    options.skipDuplicates && candidate.cueIndex == 0 && known.hasFile(candidate.name, candidate.size) -> skipped++
                    else -> {
                        fresh += candidate
                        known.addFile(candidate.name, candidate.size)
                    }
                }
            }
            val total = fresh.size
            _importProgress.value = ImportProgress(0, total, "正在读取歌曲信息…")
            val done = java.util.concurrent.atomic.AtomicInteger(0)
            // 网络歌曲的时间几乎都花在等服务器上，可以多开几个
            val remote = fresh.any { isWebUri(it.uri) }
            val gate = Semaphore(if (remote) REMOTE_PARALLELISM else IMPORT_PARALLELISM)
            var shownAt = System.currentTimeMillis()
            val now = System.currentTimeMillis()
            var order = 0
            fresh.chunked(IMPORT_BATCH).forEach { batch ->
                val read = coroutineScope {
                    batch.map { candidate ->
                        async(Dispatchers.IO) {
                            gate.withPermit {
                                if (candidate.persist) persistReadPermission(candidate.uri)
                                val outcome = runCatching { readMetadata(candidate.uri, candidate.name) }
                                // 歌词文件也在这里一起读好，写库时就不用一首一首等
                                val embeddedUsable = outcome.getOrNull()?.embeddedLyrics?.let(::usableLyrics) == true
                                val sidecar = candidate.lyricUri?.takeIf { outcome.isSuccess && !embeddedUsable }
                                    ?.let { lyricUri -> runCatching { readTextLimited(lyricUri) } }
                                val finished = done.incrementAndGet()
                                if (remote || finished % 8 == 0 || finished == total) {
                                    _importProgress.value = ImportProgress(finished, total, "正在读取歌曲信息…")
                                }
                                ReadSong(candidate, outcome, embeddedUsable, sidecar)
                            }
                        }
                    }.awaitAll()
                }
                mutex.withLock {
                    val db = helper.writableDatabase
                    db.beginTransaction()
                    try {
                        read.forEach { (candidate, outcome, embeddedUsable, sidecarText) ->
                            val index = order++
                            val raw = outcome.getOrElse { error ->
                                errors += "${candidate.name}：${error.message ?: "无法读取"}"
                                failed += candidate.key
                                return@forEach
                            }
                            val metadata = if (candidate.cueIndex > 0) raw.copy(
                                title = candidate.cueTitle ?: raw.title,
                                artist = candidate.cueArtist ?: raw.artist,
                                album = candidate.cueAlbum ?: raw.album,
                                durationMs = (candidate.cueEndMs - candidate.cueStartMs).coerceAtLeast(0L),
                                trackNumber = candidate.cueTrackNumber,
                            ) else raw
                            if (metadata.hasVideo) {
                                filtered++
                                return@forEach
                            }
                            if (options.minDurationMs > 0 && metadata.durationMs in 1 until options.minDurationMs) {
                                filtered++
                                return@forEach
                            }
                            if (options.skipDuplicates && known.hasSong(metadata.title, metadata.artist, metadata.durationMs)) {
                                skipped++
                                return@forEach
                            }
                            val id = if (candidate.cueIndex > 0) sha256("${candidate.uri}#cue=${candidate.cueIndex}")
                            else sha256(candidate.uri.toString())
                            val inserted = runCatching {
                                insertTrack(db, id, candidate, metadata, addedAt = now + index)
                            }.onFailure { error ->
                                errors += "${candidate.name}：${error.message ?: "写入失败"}"
                                failed += candidate.key
                            }.isSuccess
                            if (inserted) {
                                known.addSong(metadata.title, metadata.artist, metadata.durationMs)
                                importedIds += id
                                if (sidecarText != null && !embeddedUsable) {
                                    runCatching { importSidecarIfMissing(candidate.uri, sidecarText.getOrThrow()) }
                                        .onFailure { error -> errors += "${candidate.lyricUri?.let(::displayName)}：${error.message ?: "歌词读取失败"}" }
                                } else {
                                    metadata.embeddedLyrics?.let { text -> runCatching { storeEmbeddedLyrics(id, text) } }
                                }
                            }
                        }
                        db.setTransactionSuccessful()
                    } finally {
                        db.endTransaction()
                    }
                    // 网络导入时间长，读好的先显示出来
                    if (remote && System.currentTimeMillis() - shownAt > 3_000L) {
                        refreshLocked()
                        shownAt = System.currentTimeMillis()
                    }
                }
            }
            // 读失败的不记，下次自动扫描再试；其余的（导入了的、重复的、太短的）以后都不算新歌
            scanMemory.add(candidates.filter { !isWebUri(it.uri) && it.key !in failed }.map { it.key })
            _importProgress.value = ImportProgress(total, total, "正在写入音乐库…")
            mutex.withLock { refreshLocked() }
        } finally {
            _importProgress.value = null
        }
        return ImportReport(importedIds.size, skipped, errors, filtered, importedIds)
    }

    private fun insertTrack(db: SQLiteDatabase, id: String, candidate: ImportCandidate, metadata: Metadata, addedAt: Long) {
        val values = ContentValues().apply {
            put(COL_ID, id)
            put(COL_URI, candidate.key)
            put(COL_TITLE, metadata.title)
            put(COL_ARTIST, metadata.artist)
            put(COL_ALBUM, metadata.album)
            put(COL_DURATION, metadata.durationMs)
            put(COL_DISPLAY_NAME, candidate.name)
            put(COL_MIME, metadata.codecMime ?: candidate.mime)
            put(COL_SIZE, candidate.size.takeIf { it > 0 } ?: querySize(candidate.uri))
            putNull(COL_COVER)
            put(COL_LYRICS_INSTRUMENTAL, 0)
            put(COL_LYRICS_LOOKUP_AT, 0L)
            put(COL_FAVORITE, 0)
            put(COL_ADDED_AT, addedAt)
            put(COL_FOLDER_ID, candidate.folderId)
            put(COL_FOLDER_PATH, candidate.folderPath)
            put(COL_CUE_START, candidate.cueStartMs)
            put(COL_CUE_END, candidate.cueEndMs)
            putTags(metadata)
        }
        db.insertOrThrow(TABLE_TRACKS, null, values)
    }

    private fun ContentValues.putTags(metadata: Metadata) {
        put(COL_TRACK_NUMBER, metadata.trackNumber)
        put(COL_DISC_NUMBER, metadata.discNumber)
        put(COL_YEAR, metadata.year)
        put(COL_ALBUM_ARTIST, metadata.albumArtist)
        put(COL_COMPOSER, metadata.composer ?: "?")
        put(COL_SAMPLE_RATE, metadata.sampleRate)
        put(COL_BITS_PER_SAMPLE, metadata.bitsPerSample)
        put(COL_BITRATE, metadata.bitrate)
        put(COL_TAGS_SCANNED, 1)
    }

    /** 只补还空着的：歌手、专辑是「未知」，歌名还是文件名的。用户改过的一律不动 */
    private fun SQLiteDatabase.fillUnknownTags(id: String, fileName: String, metadata: Metadata) {
        fun fill(column: String, placeholder: String, value: String) {
            if (value.isBlank() || value == placeholder || placeholder.isBlank()) return
            update(TABLE_TRACKS, ContentValues().apply { put(column, value) }, "$COL_ID = ? AND $column = ?", arrayOf(id, placeholder))
        }
        fill(COL_ARTIST, "未知艺术家", metadata.artist)
        fill(COL_ALBUM, "未知专辑", metadata.album)
        if (metadata.title != "未知歌曲") fill(COL_TITLE, fileName.substringBeforeLast('.'), metadata.title)
    }

    suspend fun rescanTags(onlyMissing: Boolean = true): Int = withContext(Dispatchers.IO) {
        val targets = mutex.withLock {
            helper.readableDatabase.rawQuery(
                "SELECT $COL_ID, $COL_URI, $COL_DISPLAY_NAME FROM $TABLE_TRACKS" +
                    if (onlyMissing) " WHERE $COL_TAGS_SCANNED = 0" else "",
                null,
            ).use { cursor -> buildList { while (cursor.moveToNext()) add(Triple(cursor.getString(0), cursor.getString(1), cursor.getString(2))) } }
        }.filterNot { it.second.startsWith("ncm://") }
        if (targets.isEmpty()) return@withContext 0
        val names = targets.associate { it.first to it.third }
        if (!onlyMissing) RemoteCovers.forgetMissing()
        val gate = Semaphore(IMPORT_PARALLELISM)
        val done = java.util.concurrent.atomic.AtomicInteger(0)
        _importProgress.value = ImportProgress(0, targets.size, "正在扫描曲目信息…")
        try {
            targets.chunked(48).forEach { chunk ->
                val read = coroutineScope {
                    chunk.map { (id, uri, name) ->
                        async {
                            gate.withPermit {
                                val metadata = runCatching { readMetadata(Uri.parse(uri), name) }.getOrNull()
                                _importProgress.value = ImportProgress(done.incrementAndGet(), targets.size, "正在扫描曲目信息…")
                                id to metadata
                            }
                        }
                    }.awaitAll()
                }
                mutex.withLock {
                    val db = helper.writableDatabase
                    db.beginTransaction()
                    try {
                        read.forEach { (id, metadata) ->
                            val values = ContentValues()
                            if (metadata != null) values.putTags(metadata) else values.put(COL_TAGS_SCANNED, 1)
                            db.update(TABLE_TRACKS, values, "$COL_ID = ?", arrayOf(id))
                            if (metadata != null) {
                                metadata.codecMime?.let { db.update(TABLE_TRACKS, ContentValues().apply { put(COL_MIME, it) }, "$COL_ID = ?", arrayOf(id)) }
                                db.fillUnknownTags(id, names[id].orEmpty(), metadata)
                                metadata.embeddedLyrics?.takeIf { lacksLyrics(id) && usableLyrics(it) }?.let { storeEmbeddedLyrics(id, it) }
                            }
                        }
                        db.setTransactionSuccessful()
                    } finally {
                        db.endTransaction()
                    }
                }
            }
            mutex.withLock { refreshLocked() }
        } finally {
            _importProgress.value = null
        }
        targets.size
    }

    suspend fun recordPlay(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            helper.writableDatabase.execSQL(
                "UPDATE $TABLE_TRACKS SET $COL_PLAY_COUNT = $COL_PLAY_COUNT + 1, $COL_LAST_PLAYED = ? WHERE $COL_ID = ?",
                arrayOf<Any>(System.currentTimeMillis(), id),
            )
            refreshLocked()
        }
    }

    suspend fun deleteMany(ids: Collection<String>) = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        mutex.withLock {
            val tracks = queryAll().filter { it.id in ids }
            forgetFromScan(tracks)
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                ids.forEach {
                    db.delete(TABLE_TRACKS, "$COL_ID = ?", arrayOf(it))
                    keptLyricsFile(it).delete()
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            val remaining = queryAll().mapNotNullTo(HashSet()) { it.coverPath }
            tracks.mapNotNull { it.coverPath }.filter { it !in remaining }.forEach { File(it).delete() }
            refreshLocked()
        }
    }

    /** 从音乐库删掉的歌文件还在，记下来，免得启动时自动扫描又把它加回来（手动扫描仍然会） */
    private fun forgetFromScan(tracks: List<Track>) = scanMemory.add(tracks.map { it.uri }.filter { it.startsWith("content://") })

    private class DuplicateIndex(tracks: List<Track>) {
        private val uris = tracks.mapTo(HashSet()) { it.uri }
        private val files = tracks.filter { it.sizeBytes > 0 }.mapTo(HashSet()) { fileKey(it.displayName, it.sizeBytes) }
        private val songs = HashMap<String, MutableList<Long>>().apply {
            tracks.forEach { track -> songKey(track.title, track.artist)?.let { getOrPut(it) { mutableListOf() } += track.durationMs } }
        }

        fun hasUri(uri: String) = uri in uris
        fun hasFile(name: String, size: Long) = size > 0 && fileKey(name, size) in files
        fun addFile(name: String, size: Long) { if (size > 0) files += fileKey(name, size) }

        fun hasSong(title: String, artist: String, durationMs: Long): Boolean {
            val key = songKey(title, artist) ?: return false
            return songs[key]?.any { durationMs <= 0 || it <= 0 || kotlin.math.abs(it - durationMs) <= 2_000 } == true
        }

        fun addSong(title: String, artist: String, durationMs: Long) {
            songKey(title, artist)?.let { songs.getOrPut(it) { mutableListOf() } += durationMs }
        }

        private fun fileKey(name: String, size: Long) = "${name.lowercase(Locale.ROOT)}|$size"

        private fun songKey(title: String, artist: String): String? {
            if (title.isBlank() || title == "未知歌曲" || artist.isBlank() || artist == "未知艺术家") return null
            return OnlineMetadataRepository.normalize(title) + "|" + OnlineMetadataRepository.normalize(artist)
        }
    }

    private data class TreeChild(val id: String, val name: String, val mime: String, val size: Long)

    data class ScanFolder(val uri: Uri, val name: String)

    data class ScanTarget(val treeUri: Uri, val documentId: String? = null, val name: String? = null)

    private data class ReadSong(
        val candidate: ImportCandidate,
        val outcome: Result<Metadata>,
        val embeddedUsable: Boolean,
        val sidecarText: Result<String>?,
    )

    private data class ImportCandidate(
        val uri: Uri,
        val name: String,
        val size: Long,
        val mime: String?,
        val folderId: String?,
        val folderPath: String?,
        val lyricUri: Uri?,
        val persist: Boolean,
        val cueIndex: Int = 0,
        val cueTitle: String? = null,
        val cueArtist: String? = null,
        val cueAlbum: String? = null,
        val cueTrackNumber: Int = 0,
        val cueStartMs: Long = 0L,
        val cueEndMs: Long = 0L,
    ) {
        /** 存进音乐库的地址；同一个音频拆出的分轨各有各的 */
        val key: String get() = if (cueIndex > 0) "$uri#cue=$cueIndex" else uri.toString()
    }

    suspend fun importLyrics(uris: List<Uri>, preferredTrackId: String? = null): ImportReport =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                var imported = 0
                var skipped = 0
                val errors = mutableListOf<String>()
                val available = queryAll()
                for (uri in uris.distinct()) {
                    val result = runCatching {
                        persistReadPermission(uri)
                        val raw = readTextLimited(uri)
                        require(LyricsParser.parse(raw).lines.isNotEmpty()) { "未解析到有效歌词内容" }
                        val target = preferredTrackId?.let { id -> available.firstOrNull { it.id == id } }
                            ?: matchLyricsToTrack(displayName(uri), available)
                            ?: error("找不到同名歌曲")
                        writeLyricsLocked(
                            target.id,
                            StoredLyrics(
                                lyrics = raw,
                                source = "local",
                                format = detectLyricsFormat(raw),
                                confidence = 1.0,
                            ),
                        )
                        imported++
                    }
                    result.onFailure { error ->
                        errors += "${displayName(uri)}：${error.message ?: "导入失败"}"
                    }
                }
                refreshLocked()
                if (imported == 0 && errors.isEmpty()) skipped = uris.size
                ImportReport(imported, skipped, errors)
            }
        }

    suspend fun storeLyrics(id: String, lyrics: StoredLyrics) = withContext(Dispatchers.IO) {
        mutex.withLock {
            writeLyricsLocked(id, lyrics)
            refreshLocked()
        }
    }

    private fun isLocalFile(uri: String) = uri.startsWith("content://") || uri.startsWith("file://")

    /** 能读到音频文件本身的：本地文件，以及网盘里的 */
    private fun isOwnFile(uri: String) = isLocalFile(uri) || RemoteCovers.handles(uri)

    private fun usableLyrics(raw: String): Boolean = runCatching { LyricsParser.parse(raw).lines.isNotEmpty() }.getOrDefault(false)

    private fun embeddedLyricsOf(uri: String, name: String): String? {
        if (!isOwnFile(uri)) return null
        val target = Uri.parse(uri.substringBefore("#cue="))
        if (isWebUri(target) && remoteAudio.get() == null) return runCatching { withRemote(target) { embeddedLyricsOf(uri, name) } }.getOrNull()
        val raw = runCatching { readEmbeddedLyrics(target, name) }.getOrNull()
            ?: if (com.olbyine.music.playback.FfmpegAudio.isFfmpegName(name)) runCatching { readFfmpegMetadata(target, name)?.embeddedLyrics }.getOrNull() else null
        return raw?.takeIf(::usableLyrics)
    }

    /** 音频所在文件夹里的全部歌词文件：文件名 → 地址，逐字格式在前 */
    private fun lyricFilesIn(uri: String, folderId: String?): List<Pair<String, Uri>> = runCatching {
        val audio = Uri.parse(uri)
        val files = when {
            audio.scheme == "file" -> File(audio.path.orEmpty()).parentFile?.listFiles().orEmpty().map { it.name to Uri.fromFile(it) }
            !DocumentsContract.isTreeUri(audio) -> emptyList()
            else -> {
                val parent = folderId?.let(Uri::parse)?.takeIf { runCatching { DocumentsContract.isTreeUri(it) }.getOrDefault(false) }
                    ?.let(DocumentsContract::getDocumentId)
                    ?: DocumentsContract.getDocumentId(audio).substringBeforeLast('/', "")
                if (parent.isEmpty()) emptyList() else context.contentResolver.query(
                    DocumentsContract.buildChildDocumentsUriUsingTree(audio, parent),
                    arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                    null, null, null,
                )?.use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0) ?: continue
                            add(cursor.getString(1).orEmpty() to DocumentsContract.buildDocumentUriUsingTree(audio, id))
                        }
                    }
                }.orEmpty()
            }
        }
        files.filter { isSupportedLyrics(it.first) }.sortedBy { lyricPriority(it.first) }
    }.getOrDefault(emptyList())

    private fun List<Pair<String, Uri>>.named(audioName: String) = filter { baseName(it.first).equals(baseName(audioName), ignoreCase = true) }

    private fun lyricFilesOf(track: Track): List<Pair<String, Uri>> =
        if (!isLocalFile(track.uri) || "#cue=" in track.uri) emptyList() else lyricFilesIn(track.uri, track.folderId).named(track.displayName)

    private fun lyricFileText(uri: Uri): String? = runCatching { readTextLimited(uri) }.getOrNull()?.takeIf(::usableLyrics)

    private fun keptLyricsFile(id: String) = File(File(context.filesDir, "kept-lyrics").apply { mkdirs() }, "$id.json")

    private fun keptLyrics(id: String): StoredLyrics? = runCatching {
        val json = org.json.JSONObject(keptLyricsFile(id).takeIf(File::exists)?.readText() ?: return null)
        StoredLyrics(
            lyrics = json.optString("lyrics"), wordLyrics = json.optString("words"), translationLyrics = json.optString("translation"),
            romanLyrics = json.optString("roman"), source = json.optString("source"), format = json.optString("format"),
            confidence = json.optDouble("confidence").takeUnless(Double::isNaN), instrumental = json.optBoolean("instrumental"),
        )
    }.getOrNull()

    /** 这首歌能切换的歌词：音频内嵌、同文件夹的歌词文件，以及在线匹配或手动导入的那一份 */
    suspend fun lyricChoices(id: String): List<LyricChoice> = withContext(Dispatchers.IO) {
        val track = tracks.value.firstOrNull { it.id == id } ?: return@withContext emptyList()
        if (!isOwnFile(track.uri)) return@withContext emptyList()
        val stored = lyricsText(id)
        val result = mutableListOf<LyricChoice>()
        if (track.lyricsSource == "embedded" || embeddedLyricsOf(track.uri, track.displayName) != null) {
            result += LyricChoice("embedded", "音频内嵌歌词", track.lyricsSource == "embedded")
        }
        lyricFilesOf(track).forEach { (name, uri) ->
            val raw = lyricFileText(uri) ?: return@forEach
            val selected = track.lyricsSource == "local" && raw == stored?.lines && result.none { it.selected }
            result += LyricChoice("file:$uri", "同文件夹的 .${name.substringAfterLast('.').lowercase(Locale.ROOT)} 歌词", selected)
        }
        if (track.hasStoredLyrics(stored) && result.none { it.selected }) {
            result += LyricChoice("other", track.lyricsSource.orEmpty(), true)
        } else {
            keptLyrics(id)?.let { result += LyricChoice("other", it.source, false) }
        }
        if (result.size == 1 && result.single().key == "other") emptyList() else result
    }

    private fun Track.hasStoredLyrics(text: StoredLyricsText?) =
        lyricsInstrumental || !text?.lines.isNullOrBlank() || !text?.words.isNullOrBlank()

    /** 切换到另一份歌词。在线匹配或手动导入的那份先存起来，之后还能切回来 */
    suspend fun useLyrics(id: String, key: String): Boolean = withContext(Dispatchers.IO) {
        val track = tracks.value.firstOrNull { it.id == id } ?: return@withContext false
        val next = when {
            key == "embedded" -> embeddedLyricsOf(track.uri, track.displayName)?.let { plainLyrics(it, "embedded") }
            key.startsWith("file:") -> lyricFileText(Uri.parse(key.removePrefix("file:")))?.let { plainLyrics(it, "local") }
            else -> keptLyrics(id)
        } ?: return@withContext false
        val keep = lyricChoices(id).any { it.key == "other" && it.selected }
        val current = lyricsText(id)
        mutex.withLock {
            if (keep && current != null) {
                keptLyricsFile(id).writeText(
                    org.json.JSONObject()
                        .put("lyrics", current.lines.orEmpty()).put("words", current.words.orEmpty())
                        .put("translation", current.translation.orEmpty()).put("roman", current.romanization.orEmpty())
                        .put("source", track.lyricsSource.orEmpty()).put("format", track.lyricsFormat.orEmpty())
                        .put("confidence", track.lyricsConfidence).put("instrumental", track.lyricsInstrumental)
                        .toString(),
                )
            }
            writeLyricsLocked(id, next)
            refreshLocked()
        }
        true
    }

    private fun plainLyrics(raw: String, source: String) = StoredLyrics(lyrics = raw, source = source, format = detectLyricsFormat(raw), confidence = 1.0)

    /** 联网匹配歌词之前先看本地有没有：音频内嵌的优先，其次是同文件夹的歌词文件 */
    suspend fun adoptLocalLyrics(track: Track): Boolean = withContext(Dispatchers.IO) {
        val found = embeddedLyricsOf(track.uri, track.displayName)?.let { plainLyrics(it, "embedded") }
            ?: lyricFilesOf(track).firstNotNullOfOrNull { lyricFileText(it.second) }?.let { plainLyrics(it, "local") }
            ?: return@withContext false
        storeLyrics(track.id, found)
        true
    }

    private fun systemReadsCover(uri: String): Boolean {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, Uri.parse(uri.substringBefore("#cue=")))
            isPicture(retriever.embeddedPicture)
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun isPicture(bytes: ByteArray?): Boolean {
        if (bytes == null || bytes.isEmpty()) return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        return bounds.outWidth > 0 && bounds.outHeight > 0
    }

    /** 音频文件里有没有自带封面；系统读不出来的格式顺便把封面取出来存好，界面才显示得了 */
    suspend fun hasOwnCover(track: Track): Boolean = withContext(Dispatchers.IO) {
        val source = track.uri.substringBefore("#cue=")
        // 网盘一时连不上时当作有，不急着换成网上匹配的
        if (RemoteCovers.handles(source)) return@withContext runCatching { RemoteCovers.fetch(source) != null }.getOrDefault(true)
        if (!isLocalFile(track.uri)) return@withContext false
        if (systemReadsCover(track.uri)) return@withContext true
        val picture = runCatching { readMetadata(Uri.parse(track.uri.substringBefore("#cue=")), track.displayName).picture }.getOrNull()
        if (picture == null || !isPicture(picture)) return@withContext false
        track.coverPath != null || runCatching { setCover(track.id, picture) }.isSuccess
    }

    /**
     * 以前会用同文件夹的歌词盖过内嵌歌词、用联网匹配的封面盖过内嵌封面，已经入库的改回内嵌的；每个曲库只做一次。
     * 歌词只改和同文件夹文件内容一样的（自动带进来的），封面只改没有手动编辑过的。
     */
    private suspend fun preferEmbedded() {
        val prefs = context.getSharedPreferences("library_repairs", Context.MODE_PRIVATE)
        if (prefs.getBoolean("embedded_first", false)) return
        val all = mutex.withLock { queryAll() }.filter { isLocalFile(it.uri) }
        val folders = HashMap<String, List<Pair<String, Uri>>>()
        val lyrics = all.filter { it.lyricsSource == "local" && "#cue=" !in it.uri }.mapNotNull { track ->
            val embedded = embeddedLyricsOf(track.uri, track.displayName) ?: return@mapNotNull null
            val stored = lyricsText(track.id)?.lines ?: return@mapNotNull null
            val files = folders.getOrPut(track.folderId ?: track.uri.substringBeforeLast("%2F")) { lyricFilesIn(track.uri, track.folderId) }
            if (files.named(track.displayName).any { lyricFileText(it.second) == stored }) track.id to embedded else null
        }
        val covers = all.filter { it.coverPath != null && it.editedAt == 0L && systemReadsCover(it.uri) }
        if (lyrics.isNotEmpty() || covers.isNotEmpty()) mutex.withLock {
            lyrics.forEach { (id, raw) -> runCatching { storeEmbeddedLyrics(id, raw) } }
            covers.forEach { track ->
                helper.writableDatabase.update(
                    TABLE_TRACKS, ContentValues().apply { putNull(COL_COVER) }, "$COL_ID = ? AND $COL_EDITED_AT = 0", arrayOf(track.id),
                )
            }
            covers.mapNotNull { it.coverPath }.distinct().forEach(::deleteUnusedCover)
            refreshLocked()
        }
        prefs.edit().putBoolean("embedded_first", true).apply()
    }

    suspend fun markLyricsLookup(id: String, status: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            helper.writableDatabase.update(
                TABLE_TRACKS,
                ContentValues().apply {
                    put(COL_LYRICS_LOOKUP_AT, System.currentTimeMillis())
                    put(COL_LYRICS_LOOKUP_STATUS, status)
                },
                "$COL_ID = ?",
                arrayOf(id),
            )
            refreshLocked()
        }
    }

    suspend fun setFavorite(id: String, favorite: Boolean) = withContext(Dispatchers.IO) {
        mutex.withLock {
            helper.writableDatabase.update(
                TABLE_TRACKS,
                ContentValues().apply { put(COL_FAVORITE, if (favorite) 1 else 0) },
                "$COL_ID = ?",
                arrayOf(id),
            )
            refreshLocked()
        }
    }

    suspend fun backfillComposers(): Int = withContext(Dispatchers.IO) {
        val rows = mutex.withLock {
            // 以前把 UTF-16 的作曲人解成了乱码（开头总是 ÿþ），重新读一遍
            helper.writableDatabase.execSQL("UPDATE $TABLE_TRACKS SET $COL_COMPOSER = NULL WHERE $COL_COMPOSER LIKE 'ÿþ%' OR $COL_COMPOSER LIKE 'þÿ%'")
            helper.readableDatabase.rawQuery(
                "SELECT $COL_ID, $COL_URI, $COL_DISPLAY_NAME FROM $TABLE_TRACKS WHERE $COL_COMPOSER IS NULL",
                null,
            ).use { cursor -> buildList { while (cursor.moveToNext()) add(Triple(cursor.getString(0), cursor.getString(1), cursor.getString(2).orEmpty())) } }
        }.filterNot { row -> row.second.startsWith("ncm://") || row.second.startsWith("sc://") || row.second.startsWith("kw://") || row.second.startsWith("nd:") }
        if (rows.isEmpty()) return@withContext 0
        var done = 0
        rows.chunked(24).forEach { chunk ->
            val updates = chunk.map { (id, uri, name) ->
                val composer = runCatching {
                    val target = Uri.parse(uri)
                    if (isWebUri(target)) withRemote(target) { embeddedComposer(target) } else embeddedComposer(target) ?: run {
                        val retriever = MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(context, target)
                            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER)?.trim()?.ifEmpty { null }
                        } finally {
                            retriever.release()
                        }
                    }
                }.getOrNull()
                id to composer
            }
            mutex.withLock {
                val db = helper.writableDatabase
                db.beginTransaction()
                try {
                    updates.forEach { (id, composer) ->
                        db.update(TABLE_TRACKS, ContentValues().apply { put(COL_COMPOSER, composer ?: "?") }, "$COL_ID = ?", arrayOf(id))
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
            done += updates.size
        }
        mutex.withLock { refreshLocked() }
        done
    }

    suspend fun setComposers(values: Map<String, Pair<String, String?>>) = withContext(Dispatchers.IO) {
        if (values.isEmpty()) return@withContext
        mutex.withLock {
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                values.forEach { (id, value) ->
                    db.update(TABLE_TRACKS, ContentValues().apply {
                        put(COL_COMPOSER, value.first)
                        put(COL_COMPOSER_CREDIT, value.second)
                    }, "$COL_ID = ?", arrayOf(id))
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            refreshLocked()
        }
    }

    suspend fun updateMetadata(id: String, title: String, artist: String, album: String, edited: Boolean = false) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                helper.writableDatabase.update(
                    TABLE_TRACKS,
                    textValues(title, artist, album).apply { if (edited) put(COL_EDITED_AT, System.currentTimeMillis()) },
                    "$COL_ID = ?",
                    arrayOf(id),
                )
                refreshLocked()
            }
        }

    private fun textValues(title: String, artist: String, album: String) = ContentValues().apply {
        put(COL_TITLE, title.trim().ifEmpty { "未知歌曲" })
        put(COL_ARTIST, artist.trim().ifEmpty { UNKNOWN_ARTIST })
        put(COL_ALBUM, album.trim().ifEmpty { UNKNOWN_ALBUM })
        put(COL_LYRICS_LOOKUP_AT, 0L)
        putNull(COL_LYRICS_LOOKUP_STATUS)
    }

    /** 「编辑歌曲信息」里改的内容；[cover] 为空是没换封面，[sizeBytes] 是源文件改完之后的大小 */
    suspend fun saveEdit(id: String, title: String, artist: String, album: String, cover: ByteArray?, sizeBytes: Long? = null) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val previous = if (cover == null) null else queryAll().firstOrNull { it.id == id }?.coverPath
            val path = cover?.let { requireNotNull(storeUserCover(it)) { "封面图片无效" } }
            helper.writableDatabase.update(
                TABLE_TRACKS,
                textValues(title, artist, album).apply {
                    put(COL_EDITED_AT, System.currentTimeMillis())
                    path?.let { put(COL_COVER, it) }
                    sizeBytes?.let { put(COL_SIZE, it) }
                },
                "$COL_ID = ?",
                arrayOf(id),
            )
            previous?.takeIf { it != path }?.let(::deleteUnusedCover)
            refreshLocked()
        }
    }

    private val sourceWriter by lazy { SourceFileWriter(File(context.noBackupFilesDir, "source-edit")) }
    private val sourceLock = Mutex()

    /**
     * 把歌名、艺术家、专辑和封面直接写进音频文件，成功后曲库里也一起改。
     * [release] 用来让播放器先松开这个文件再写，写完接着放。
     */
    internal suspend fun writeSource(
        id: String,
        title: String,
        artist: String,
        album: String,
        picked: ByteArray?,
        release: suspend (block: suspend () -> Unit) -> Unit,
    ): SourceEdit = withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
        val track = tracks.value.firstOrNull { it.id == id } ?: return@withContext SourceEdit.Failed("这首歌已经不在音乐库里了")
        track.sourceEditObstacle()?.let { return@withContext SourceEdit.Failed(it) }
        sourceLock.withLock {
            val access = when (val access = SourceFiles.open(context, Uri.parse(track.uri))) {
                is SourceAccess.Open -> access
                is SourceAccess.Ask -> return@withLock SourceEdit.Ask(access.request)
                is SourceAccess.PickFolder -> return@withLock SourceEdit.PickFolder(access.start)
                is SourceAccess.Refused -> return@withLock SourceEdit.Failed(access.reason)
            }
            try {
                access.file.use { descriptor ->
                    val file = SourceFile(
                        java.io.FileInputStream(descriptor.fileDescriptor).channel,
                        java.io.FileOutputStream(descriptor.fileDescriptor).channel,
                    )
                    val current = SourceTagEditor.read(file.reader, track.displayName)
                    val change = TagChange(
                        title = title.trim().ifEmpty { null },
                        // 「未知艺术家」只是界面上的占位，不能写进文件
                        artist = artist.trim().takeIf { it != UNKNOWN_ARTIST },
                        album = album.trim().takeIf { it != UNKNOWN_ALBUM },
                        cover = picked ?: shownCover(track, current.cover),
                    )
                    val pieces = SourceTagEditor.plan(file.reader, track.displayName, change)
                    if (pieces != null) {
                        val write: suspend () -> Unit = { sourceWriter.write(file, access.uri.toString(), track.displayName, pieces) }
                        if (sourceWriter.movesAudio(pieces)) release(write) else write()
                    }
                    saveEdit(id, title, artist, album, picked, file.input.size())
                    if (pieces == null) SourceEdit.Unchanged else SourceEdit.Done
                }
            } catch (error: TagEditException) {
                SourceEdit.Failed(error.message.orEmpty())
            } catch (error: Exception) {
                SourceEdit.Failed("修改失败：${error.message ?: "读取文件出错"}")
            }
        }
    }

    /** 界面上显示的是匹配来的或之前换过的封面，而文件里没有这一张，就一起写进去 */
    private fun shownCover(track: Track, embedded: ByteArray?): ByteArray? {
        val shown = track.coverPath?.let(::File)?.takeIf { it.parentFile?.name == USER_COVERS && it.isFile } ?: return null
        // 曲库里存的是缩小过的，文件里已经有同一张的大图时不要拿小图去盖
        if (embedded != null && runCatching { shrinkCover(embedded) }.getOrNull()?.let { sha256Bytes(it) + ".cover" } == shown.name) return null
        return runCatching { CoverPicture.tidy(shown.readBytes()) }.getOrNull()?.takeIf { !it.contentEquals(embedded) }
    }

    /** 为了改源文件重新选的文件夹。只留下写权限，不加进扫描列表 */
    fun allowEditing(folder: Uri, track: Track): Boolean {
        if (!SourceFiles.covers(folder, Uri.parse(track.uri))) return false
        val known = context.contentResolver.persistedUriPermissions.any { it.uri == folder && it.isReadPermission }
        if (!known) folderPrefs.edit().putStringSet("hidden", hiddenFolders() + folder.toString()).apply()
        SourceFiles.persist(context, folder)
        return true
    }

    /** 上次改源文件改到一半应用就没了的，把原文件还原 */
    suspend fun recoverSourceEdits() = withContext(Dispatchers.IO) {
        sourceLock.withLock {
            sourceWriter.recover { uri, restore ->
                val access = SourceFiles.open(context, Uri.parse(uri)) as? SourceAccess.Open ?: error("暂时打不开")
                access.file.use { restore(java.io.FileOutputStream(it.fileDescriptor).channel) }
            }
        }
    }

    suspend fun setCover(id: String, bytes: ByteArray, edited: Boolean = false) = withContext(Dispatchers.IO) {
        require(bytes.size in 1..MAX_COVER_BYTES) { "封面图片无效" }
        mutex.withLock {
            val previous = queryAll().firstOrNull { it.id == id }?.coverPath
            val file = File(storeUserCover(bytes) ?: throw IllegalArgumentException("封面图片无效"))
            helper.writableDatabase.update(
                TABLE_TRACKS,
                ContentValues().apply {
                    put(COL_COVER, file.absolutePath)
                    if (edited) put(COL_EDITED_AT, System.currentTimeMillis())
                },
                "$COL_ID = ?",
                arrayOf(id),
            )
            previous?.takeIf { it != file.absolutePath }?.let(::deleteUnusedCover)
            refreshLocked()
        }
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val track = queryAll().firstOrNull { it.id == id }
            forgetFromScan(listOfNotNull(track))
            helper.writableDatabase.delete(TABLE_TRACKS, "$COL_ID = ?", arrayOf(id))
            track?.coverPath?.let(::deleteUnusedCover)
            keptLyricsFile(id).delete()
            val managedAudioDir = File(context.filesDir, LEGACY_AUDIO_DIR).canonicalFile
            track?.uri?.let(Uri::parse)?.takeIf { it.scheme == "file" }?.path?.let(::File)?.let { audio ->
                if (runCatching { audio.canonicalFile.parentFile == managedAudioDir }.getOrDefault(false)) {
                    audio.delete()
                }
            }
            refreshLocked()
        }
    }

    suspend fun createPlaylist(name: String): Playlist = withContext(Dispatchers.IO) {
        mutex.withLock {
            val cleanName = playlistName(name)
            val id = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val db = helper.writableDatabase
            val nextOrder = db.rawQuery(
                "SELECT COALESCE(MAX($COL_SORT_ORDER), -1) + 1 FROM $TABLE_PLAYLISTS",
                null,
            ).use { cursor -> cursor.moveToFirst(); cursor.getInt(0) }
            db.insertOrThrow(TABLE_PLAYLISTS, null, ContentValues().apply {
                put(COL_ID, id)
                put(COL_NAME, cleanName)
                put(COL_SORT_ORDER, nextOrder)
                put(COL_CREATED_AT, now)
                put(COL_UPDATED_AT, now)
            })
            refreshLocked()
            checkNotNull(_playlists.value.firstOrNull { it.id == id })
        }
    }

    suspend fun createPlaylistWithTracks(name: String, trackIds: List<String>): Playlist = withContext(Dispatchers.IO) {
        mutex.withLock {
            val cleanName = playlistName(name.take(80))
            val id = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                val nextOrder = db.rawQuery(
                    "SELECT COALESCE(MAX($COL_SORT_ORDER), -1) + 1 FROM $TABLE_PLAYLISTS",
                    null,
                ).use { cursor -> cursor.moveToFirst(); cursor.getInt(0) }
                db.insertOrThrow(TABLE_PLAYLISTS, null, ContentValues().apply {
                    put(COL_ID, id)
                    put(COL_NAME, cleanName)
                    put(COL_SORT_ORDER, nextOrder)
                    put(COL_CREATED_AT, now)
                    put(COL_UPDATED_AT, now)
                })
                trackIds.distinct().filter { trackExists(db, it) }.forEachIndexed { index, trackId ->
                    db.insertWithOnConflict(
                        TABLE_PLAYLIST_TRACKS,
                        null,
                        ContentValues().apply {
                            put(COL_PLAYLIST_ID, id)
                            put(COL_TRACK_ID, trackId)
                            put(COL_SORT_ORDER, index)
                        },
                        SQLiteDatabase.CONFLICT_IGNORE,
                    )
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            refreshLocked()
            checkNotNull(_playlists.value.firstOrNull { it.id == id })
        }
    }

    suspend fun renamePlaylist(id: String, name: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            requirePlaylistUpdate(id, ContentValues().apply {
                put(COL_NAME, playlistName(name))
                put(COL_UPDATED_AT, System.currentTimeMillis())
            })
            refreshLocked()
        }
    }

    suspend fun deletePlaylist(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            check(helper.writableDatabase.delete(TABLE_PLAYLISTS, "$COL_ID = ?", arrayOf(id)) == 1) {
                "歌单不存在"
            }
            helper.writableDatabase.execSQL(
                "DELETE FROM $TABLE_TRACKS WHERE $COL_STREAMED = 1 AND $COL_ID NOT IN " +
                    "(SELECT DISTINCT $COL_TRACK_ID FROM $TABLE_PLAYLIST_TRACKS)",
            )
            refreshLocked()
        }
    }

    suspend fun addToPlaylist(id: String, trackId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val db = helper.writableDatabase
            requirePlaylistExists(db, id)
            require(trackExists(db, trackId)) { "歌曲不存在" }
            // 新加的歌排在歌单最上面
            val nextOrder = db.rawQuery(
                "SELECT COALESCE(MIN($COL_SORT_ORDER), 1) - 1 FROM $TABLE_PLAYLIST_TRACKS WHERE $COL_PLAYLIST_ID = ?",
                arrayOf(id),
            ).use { cursor -> cursor.moveToFirst(); cursor.getInt(0) }
            val inserted = db.insertWithOnConflict(
                TABLE_PLAYLIST_TRACKS,
                null,
                ContentValues().apply {
                    put(COL_PLAYLIST_ID, id)
                    put(COL_TRACK_ID, trackId)
                    put(COL_SORT_ORDER, nextOrder)
                },
                SQLiteDatabase.CONFLICT_IGNORE,
            )
            if (inserted != -1L) touchPlaylist(db, id)
            refreshLocked()
        }
    }

    suspend fun addStreamedToPlaylist(id: String, tracks: List<Track>): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (tracks.isEmpty()) return@withLock 0
            val db = helper.writableDatabase
            requirePlaylistExists(db, id)
            // 新加的一批排在歌单最上面，批内保持原来的先后
            var nextOrder = db.rawQuery(
                "SELECT COALESCE(MIN($COL_SORT_ORDER), 0) FROM $TABLE_PLAYLIST_TRACKS WHERE $COL_PLAYLIST_ID = ?",
                arrayOf(id),
            ).use { cursor -> cursor.moveToFirst(); cursor.getInt(0) } - tracks.distinctBy(Track::id).size
            var added = 0
            db.beginTransaction()
            try {
                tracks.distinctBy(Track::id).forEach { incoming ->
                    db.insertWithOnConflict(TABLE_TRACKS, null, streamedValues(incoming), SQLiteDatabase.CONFLICT_IGNORE)
                    // uri 唯一：同一首歌以前用别的 id 存过时，歌单要指向那条已有记录，不能留下悬空的 id
                    val existingId = db.rawQuery(
                        "SELECT $COL_ID FROM $TABLE_TRACKS WHERE $COL_ID = ? OR $COL_URI = ? ORDER BY $COL_ID = ? DESC LIMIT 1",
                        arrayOf(incoming.id, incoming.uri, incoming.id),
                    ).use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null } ?: return@forEach
                    val track = if (existingId == incoming.id) incoming else incoming.copy(id = existingId)
                    // 同一首网易云的歌以前从网易云歌单加过：这次是从洛雪加的，要改走自定义源，不能还用旧地址
                    if (LxTrackRouting.isImportedNetease(incoming.id, incoming.uri)) {
                        db.updateWithOnConflict(
                            TABLE_TRACKS,
                            ContentValues().apply { put(COL_URI, incoming.uri) },
                            "$COL_ID = ? AND $COL_STREAMED = 1 AND $COL_URI NOT LIKE '%lx=1%'",
                            arrayOf(track.id),
                            SQLiteDatabase.CONFLICT_IGNORE,
                        )
                    }
                    val artwork = track.artworkUrl
                    if (!artwork.isNullOrBlank()) {
                        db.update(
                            TABLE_TRACKS,
                            ContentValues().apply { put(COL_ARTWORK_URL, artwork) },
                            "$COL_ID = ? AND ($COL_ARTWORK_URL IS NULL OR $COL_ARTWORK_URL = '')",
                            arrayOf(track.id),
                        )
                    }
                    val inserted = db.insertWithOnConflict(
                        TABLE_PLAYLIST_TRACKS,
                        null,
                        ContentValues().apply {
                            put(COL_PLAYLIST_ID, id)
                            put(COL_TRACK_ID, track.id)
                            put(COL_SORT_ORDER, nextOrder)
                        },
                        SQLiteDatabase.CONFLICT_IGNORE,
                    )
                    if (inserted != -1L) {
                        added += 1
                        nextOrder += 1
                    }
                }
                if (added > 0) touchPlaylist(db, id)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            refreshLocked()
            added
        }
    }

    private fun streamedValues(track: Track): ContentValues = ContentValues().apply {
        put(COL_ID, track.id)
        put(COL_URI, track.uri)
        put(COL_TITLE, track.title)
        put(COL_ARTIST, track.artist)
        put(COL_ALBUM, track.album)
        put(COL_DURATION, track.durationMs)
        put(COL_DISPLAY_NAME, track.displayName)
        put(COL_MIME, track.mimeType)
        put(COL_SIZE, track.sizeBytes)
        put(COL_ARTWORK_URL, track.artworkUrl)
        put(COL_LYRICS_INSTRUMENTAL, if (track.lyricsInstrumental) 1 else 0)
        put(COL_LYRICS_LOOKUP_AT, 0L)
        put(COL_FAVORITE, if (track.favorite) 1 else 0)
        put(COL_ADDED_AT, System.currentTimeMillis())
        put(COL_PLAY_COUNT, track.playCount)
        put(COL_LAST_PLAYED, track.lastPlayedAt)
        put(COL_STREAMED, 1)
        put(COL_TAGS_SCANNED, 1)
    }

    suspend fun removeFromPlaylist(id: String, trackId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val db = helper.writableDatabase
            requirePlaylistExists(db, id)
            if (db.delete(
                    TABLE_PLAYLIST_TRACKS,
                    "$COL_PLAYLIST_ID = ? AND $COL_TRACK_ID = ?",
                    arrayOf(id, trackId),
                ) > 0
            ) {
                touchPlaylist(db, id)
                db.execSQL(
                    "DELETE FROM $TABLE_TRACKS WHERE $COL_STREAMED = 1 AND $COL_ID = ? AND $COL_ID NOT IN " +
                        "(SELECT DISTINCT $COL_TRACK_ID FROM $TABLE_PLAYLIST_TRACKS)",
                    arrayOf(trackId),
                )
            }
            refreshLocked()
        }
    }

    suspend fun reorderPlaylistTracks(id: String, orderedTrackIds: List<String>) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val db = helper.writableDatabase
                requirePlaylistExists(db, id)
                val existing = playlistTrackIds(db, id)
                require(orderedTrackIds.size == existing.size &&
                    orderedTrackIds.toSet() == existing.toSet()) { "歌单歌曲顺序与当前内容不一致" }
                db.beginTransaction()
                try {
                    orderedTrackIds.forEachIndexed { index, trackId ->
                        db.update(
                            TABLE_PLAYLIST_TRACKS,
                            ContentValues().apply { put(COL_SORT_ORDER, index) },
                            "$COL_PLAYLIST_ID = ? AND $COL_TRACK_ID = ?",
                            arrayOf(id, trackId),
                        )
                    }
                    touchPlaylist(db, id)
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                refreshLocked()
            }
        }

    suspend fun reorderPlaylists(orderedIds: List<String>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val db = helper.writableDatabase
            val existing = queryPlaylists().map(Playlist::id)
            require(orderedIds.size == existing.size && orderedIds.toSet() == existing.toSet()) {
                "歌单顺序与当前内容不一致"
            }
            db.beginTransaction()
            try {
                orderedIds.forEachIndexed { index, id ->
                    db.update(
                        TABLE_PLAYLISTS,
                        ContentValues().apply { put(COL_SORT_ORDER, index) },
                        "$COL_ID = ?",
                        arrayOf(id),
                    )
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            refreshLocked()
        }
    }

    private fun importOne(
        uri: Uri,
        persistPermission: Boolean,
        folderId: String? = null,
        folderPath: String? = null,
    ): Boolean {
        val uriText = uri.toString()
        if (helper.readableDatabase.rawQuery(
                "SELECT 1 FROM $TABLE_TRACKS WHERE $COL_URI = ? LIMIT 1",
                arrayOf(uriText),
            ).use { it.moveToFirst() }
        ) {
            if (folderId != null) helper.writableDatabase.update(
                TABLE_TRACKS,
                ContentValues().apply {
                    put(COL_FOLDER_ID, folderId)
                    put(COL_FOLDER_PATH, folderPath)
                },
                "$COL_URI = ? AND $COL_FOLDER_ID IS NULL",
                arrayOf(uriText),
            )
            return false
        }

        if (persistPermission) persistReadPermission(uri)
        val name = displayName(uri)
        val mime = context.contentResolver.getType(uri)
        require(uri.scheme == "file" || isSupportedAudio(name, mime)) { "不支持的音频格式" }
        val metadata = runCatching { readMetadata(uri, name) }.getOrElse {
            Metadata(
                title = baseName(name).ifBlank { "未知歌曲" },
                artist = "未知艺术家",
                album = "未知专辑",
                durationMs = 0L,
                picture = null,
            )
        }
        val id = sha256(uriText)
        val values = ContentValues().apply {
            put(COL_ID, id)
            put(COL_URI, uriText)
            put(COL_TITLE, metadata.title)
            put(COL_ARTIST, metadata.artist)
            put(COL_ALBUM, metadata.album)
            put(COL_DURATION, metadata.durationMs)
            put(COL_DISPLAY_NAME, name)
            put(COL_MIME, metadata.codecMime ?: mime)
            put(COL_SIZE, querySize(uri))
            putNull(COL_COVER)
            putNull(COL_LYRICS)
            putNull(COL_WORD_LYRICS)
            putNull(COL_TRANSLATION_LYRICS)
            putNull(COL_ROMAN_LYRICS)
            putNull(COL_LYRICS_SOURCE)
            putNull(COL_LYRICS_FORMAT)
            putNull(COL_LYRICS_CONFIDENCE)
            put(COL_LYRICS_INSTRUMENTAL, 0)
            put(COL_LYRICS_LOOKUP_AT, 0L)
            putNull(COL_LYRICS_LOOKUP_STATUS)
            put(COL_FAVORITE, 0)
            put(COL_ADDED_AT, System.currentTimeMillis())
            put(COL_FOLDER_ID, folderId)
            put(COL_FOLDER_PATH, folderPath)
            putTags(metadata)
        }
        helper.writableDatabase.insertOrThrow(TABLE_TRACKS, null, values)
        return true
    }

    private fun persistReadPermission(uri: Uri) {
        if (uri.scheme == "content") SourceFiles.persist(context, uri)
    }

    private fun readMetadata(uri: Uri, fallbackName: String): Metadata {
        if (!isWebUri(uri)) return readAnyMetadata(uri, fallbackName)
        // 服务器不支持分段读取时，还是交给系统自己去连
        return try {
            withRemote(uri) { readAnyMetadata(uri, fallbackName) }
        } catch (_: RemoteAudio.NoRangeException) {
            readAnyMetadata(uri, fallbackName)
        }
    }

    /** 打开网盘里的文件，[block] 里的读取都从它身上取 */
    private fun <T> withRemote(uri: Uri, block: () -> T): T {
        val remote = RemoteAudio(uri.toString(), remoteHeaders(uri.toString()))
        remoteAudio.set(remote)
        try {
            val result = block()
            // 中途断网读到的是残缺信息，宁可报错让用户重新导入
            remote.failure?.let { throw it }
            return result
        } catch (error: Throwable) {
            throw remote.failure ?: error
        } finally {
            remoteAudio.remove()
        }
    }

    private fun readAnyMetadata(uri: Uri, fallbackName: String): Metadata {
        if (com.olbyine.music.playback.FfmpegAudio.isFfmpegName(fallbackName)) {
            readFfmpegMetadata(uri, fallbackName)?.let { return it }
        }
        val meta = readSystemMetadata(uri, fallbackName)
        // WebM、RF64 这类文件里明明有标签，系统却读不出来：专辑都没有就再让 FFmpeg 读一遍
        if (meta.album != "未知专辑" || meta.hasVideo || !canReadDirectly(uri)) return meta
        val probe = com.olbyine.music.playback.FfmpegAudio.probe(context, uri, fallbackName, remoteAudio.get()) ?: return meta
        val (title, artist, album, albumArtist) = TagCharset.repair(listOf(
            probe.tag("title"),
            probe.tag("artist", "author", "performer"),
            probe.tag("album"),
            probe.tag("album_artist", "album artist", "albumartist"),
        ))
        return meta.copy(
            title = title ?: meta.title,
            artist = artist ?: meta.artist,
            album = album ?: meta.album,
            albumArtist = meta.albumArtist ?: albumArtist,
            picture = meta.picture ?: probe.cover,
            trackNumber = meta.trackNumber.takeIf { it > 0 } ?: (leadingNumber(probe.tag("track", "tracknumber")) ?: 0).coerceIn(0, 9_999),
            discNumber = meta.discNumber.takeIf { it > 0 } ?: (leadingNumber(probe.tag("disc", "discnumber")) ?: 0).coerceIn(0, 999),
            year = meta.year.takeIf { it > 0 } ?: probe.tag("date", "year")?.let { Regex("\\d{4}").find(it)?.value?.toIntOrNull() } ?: 0,
            composer = meta.composer ?: probe.tag("composer"),
            embeddedLyrics = meta.embeddedLyrics ?: EmbeddedLyrics.richest(probe.tags.filterKeys { "lyric" in it }.values.toList()),
        )
    }

    private fun readSystemMetadata(uri: Uri, fallbackName: String): Metadata {
        val base = runCatching { readMetadataGeneral(uri, fallbackName) }
        if (!isWavName(fallbackName)) return base.getOrThrow()
        // 32 位浮点之类的 WAV 系统常读不出（时长 0，甚至直接报错），自己从文件头补上
        val format = wavFormat(uri) ?: return base.getOrThrow()
        val meta = base.getOrNull() ?: run {
            val tags = readWavTags(uri, fallbackName)
            val fromName = parseFileName(fallbackName)
            Metadata(
                title = tags?.title ?: fromName.title.ifBlank { fallbackName.substringBeforeLast('.').ifBlank { "未知歌曲" } },
                artist = tags?.artist ?: fromName.artist ?: "未知艺术家",
                album = tags?.album ?: "未知专辑",
                durationMs = 0L,
                picture = tags?.picture,
                trackNumber = (tags?.track?.takeIf { it > 0 } ?: fromName.track ?: 0).coerceIn(0, 9_999),
                discNumber = (tags?.disc?.takeIf { it > 0 } ?: fromName.disc ?: 0).coerceIn(0, 999),
                year = tags?.year ?: 0,
                albumArtist = tags?.albumArtist,
                composer = tags?.composer,
                embeddedLyrics = runCatching { readEmbeddedLyrics(uri, fallbackName) }.getOrNull(),
            )
        }
        return meta.copy(
            durationMs = meta.durationMs.takeIf { it > 0L } ?: format.durationMs,
            sampleRate = meta.sampleRate.takeIf { it > 0 } ?: format.sampleRate,
            bitsPerSample = meta.bitsPerSample.takeIf { it > 0 } ?: format.bitsPerSample,
            bitrate = meta.bitrate.takeIf { it > 0 } ?: format.bitrate,
        )
    }

    private fun readMetadataGeneral(uri: Uri, fallbackName: String): Metadata {
        if (fallbackName.substringAfterLast('.', "").lowercase(Locale.ROOT) in com.olbyine.music.playback.HiResProbe.EXTENSIONS) {
            runCatching { readHiResMetadata(uri, fallbackName) }.getOrNull()?.let { return it }
        }
        val direct = runCatching { readMetadataDirect(uri, fallbackName) }.getOrNull()
        if (direct != null && direct.durationMs > 0L && direct.picture != null) return direct
        val flac = runCatching { readFlacMetadata(uri, fallbackName) }.getOrNull()
        if (flac == null) return direct ?: error("无法读取音频信息")
        if (direct == null) return flac
        return direct.copy(
            title = direct.title.takeUnless { it.isBlank() || it == "未知歌曲" } ?: flac.title,
            artist = direct.artist.takeUnless { it.isBlank() || it == "未知艺术家" } ?: flac.artist,
            album = direct.album.takeUnless { it.isBlank() || it == "未知专辑" } ?: flac.album,
            durationMs = if (direct.durationMs > 0L) direct.durationMs else flac.durationMs,
            picture = direct.picture ?: flac.picture,
            trackNumber = if (direct.trackNumber > 0) direct.trackNumber else flac.trackNumber,
            year = if (direct.year > 0) direct.year else flac.year,
            albumArtist = direct.albumArtist ?: flac.albumArtist,
        )
    }

    private fun readFlacMetadata(uri: Uri, fallbackName: String): Metadata? {
        val stream = runCatching { openAudio(uri) }.getOrNull() ?: return null
        val tags = stream.use { readFlacTags(it) } ?: return null
        return Metadata(
            title = tags.title?.takeIf(String::isNotBlank) ?: parseFileName(fallbackName).title.ifBlank { "未知歌曲" },
            artist = tags.artist?.takeIf(String::isNotBlank) ?: "未知艺术家",
            album = tags.album?.takeIf(String::isNotBlank) ?: "未知专辑",
            durationMs = tags.durationMs,
            picture = tags.cover,
            trackNumber = tags.track.coerceIn(0, 9_999),
            year = tags.year,
            albumArtist = tags.albumArtist,
        )
    }

    private fun readMetadataDirect(uri: Uri, fallbackName: String): Metadata {
        val retriever = MediaMetadataRetriever()
        try {
            try {
                val remote = remoteAudio.get()
                if (remote != null) retriever.setDataSource(remote)
                else if (isWebUri(uri)) retriever.setDataSource(uri.toString(), remoteHeaders(uri.toString()))
                else retriever.setDataSource(context, uri)
            } catch (error: Exception) {
                if (fallbackName.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("aif", "aiff", "aifc")) {
                    return readAiffMetadata(uri, fallbackName) ?: throw error
                }
                throw error
            }
            fun tag(key: Int) = retriever.extractMetadata(key)?.trim()?.takeIf(String::isNotEmpty)
            val wav = readWavTags(uri, fallbackName)
            fun own(retrieved: String?, fromFile: String?): String? = when {
                retrieved == null -> fromFile
                fromFile != null && TagCharset.looksMojibake(retrieved) && !TagCharset.looksMojibake(fromFile) -> fromFile
                else -> retrieved
            }
            val (rawTitle, rawArtist, rawAlbum, rawAlbumArtist) = TagCharset.repair(listOf(
                own(tag(MediaMetadataRetriever.METADATA_KEY_TITLE), wav?.title),
                own(tag(MediaMetadataRetriever.METADATA_KEY_ARTIST), wav?.artist),
                own(tag(MediaMetadataRetriever.METADATA_KEY_ALBUM), wav?.album),
                own(tag(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST), wav?.albumArtist),
            ))
            val fromName = parseFileName(fallbackName)
            val title = rawTitle
                ?: fromName.title.ifBlank { fallbackName.substringBeforeLast('.').ifBlank { "未知歌曲" } }
            val artist = rawArtist ?: fromName.artist ?: "未知艺术家"
            val album = rawAlbum ?: "未知专辑"
            val duration = tag(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            val track = leadingNumber(tag(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)) ?: wav?.track?.takeIf { it > 0 } ?: fromName.track ?: 0
            val disc = leadingNumber(tag(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)) ?: wav?.disc?.takeIf { it > 0 } ?: fromName.disc ?: 0
            return Metadata(
                title = title,
                artist = artist,
                album = album,
                durationMs = duration,
                // 网络歌曲的封面没有真的下载
                picture = if (remoteAudio.get() != null) null else retriever.embeddedPicture ?: wav?.picture,
                trackNumber = track.coerceIn(0, 9_999),
                discNumber = disc.coerceIn(0, 999),
                year = tag(MediaMetadataRetriever.METADATA_KEY_YEAR)?.take(4)?.toIntOrNull()
                    // MP4 一类的「日期」其实是文件的生成时间，不是专辑年份
                    ?: tag(MediaMetadataRetriever.METADATA_KEY_DATE)?.takeUnless { it.matches(Regex("\\d{8}T.*")) }?.take(4)?.toIntOrNull() ?: wav?.year ?: 0,
                albumArtist = rawAlbumArtist,
                composer = embeddedComposer(uri) ?: tag(MediaMetadataRetriever.METADATA_KEY_COMPOSER) ?: wav?.composer,
                sampleRate = tag(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull() ?: 0,
                bitsPerSample = tag(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull() ?: 0,
                bitrate = tag(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0,
                hasVideo = tag(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes",
                embeddedLyrics = runCatching { readEmbeddedLyrics(uri, fallbackName) }.getOrNull(),
            )
        } finally {
            retriever.release()
        }
    }

    private fun embeddedComposer(uri: Uri): String? {
        if (!canReadDirectly(uri)) return null
        val values = ComposerTags.read { runCatching { openAudio(uri) }.getOrNull() }
        return values.joinToString(" / ").trim().takeIf(String::isNotEmpty)
    }

    private fun readWavTags(uri: Uri, fallbackName: String): WavTags? {
        if (!canReadDirectly(uri)) return null
        if (fallbackName.substringAfterLast('.', "").lowercase(Locale.ROOT) !in setOf("wav", "wave")) return null
        return runCatching { openAudio(uri)?.use { WavTags.read(it) } }.getOrNull()
    }

    /** 走 FFmpeg 的歌还没记下真实编码的（老版本导入的），补上编码，顺带补时长 / 采样率 / 位深 / 码率 */
    private suspend fun repairFfmpegTracks() {
        if (!com.olbyine.music.playback.FfmpegNative.available) return
        data class Row(val id: String, val uri: String, val name: String, val duration: Long, val rate: Int, val bits: Int, val bitrate: Int)
        val rows = mutex.withLock {
            helper.readableDatabase.rawQuery(
                "SELECT $COL_ID, $COL_URI, $COL_DISPLAY_NAME, $COL_DURATION, $COL_SAMPLE_RATE, $COL_BITS_PER_SAMPLE, $COL_BITRATE FROM $TABLE_TRACKS " +
                    "WHERE $COL_MIME IS NULL OR $COL_MIME NOT LIKE '${com.olbyine.music.playback.FfmpegAudio.MIME_PREFIX}%'",
                null,
            ).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(2).orEmpty()
                        if (!com.olbyine.music.playback.FfmpegAudio.isFfmpegName(name)) continue
                        add(Row(cursor.getString(0), cursor.getString(1), name, cursor.getLong(3), cursor.getInt(4), cursor.getInt(5), cursor.getInt(6)))
                    }
                }
            }
        }.filter { it.uri.startsWith("content://") || it.uri.startsWith("file://") }
        if (rows.isEmpty()) return
        val updates = rows.mapNotNull { row ->
            val probe = com.olbyine.music.playback.FfmpegAudio.probe(context, Uri.parse(row.uri), row.name) ?: return@mapNotNull null
            if (probe.codec.isBlank()) return@mapNotNull null
            row.id to ContentValues().apply {
                put(COL_MIME, com.olbyine.music.playback.FfmpegAudio.mimeOf(probe.codec, probe.format))
                if (row.duration <= 0 && probe.durationMs > 0 && '#' !in row.uri) put(COL_DURATION, probe.durationMs)
                if (row.rate <= 0 && probe.sampleRate > 0) put(COL_SAMPLE_RATE, probe.sampleRate)
                if (row.bits <= 0 && probe.bits > 0) put(COL_BITS_PER_SAMPLE, probe.bits)
                if (row.bitrate <= 0 && probe.bitrate > 0) put(COL_BITRATE, probe.bitrate)
            }
        }
        if (updates.isEmpty()) return
        mutex.withLock {
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                updates.forEach { (id, values) -> db.update(TABLE_TRACKS, values, "$COL_ID = ?", arrayOf(id)) }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            refreshLocked()
        }
    }

    /** 以前把 ID3 里按音节计时的歌词拆成了一字一行，已经入库的重新读一遍；每个曲库只做一次 */
    private suspend fun repairSyllableLyrics() {
        val prefs = context.getSharedPreferences("library_repairs", Context.MODE_PRIVATE)
        if (prefs.getBoolean("sylt_lines", false)) return
        val rows = mutex.withLock {
            helper.readableDatabase.rawQuery(
                "SELECT $COL_ID, $COL_URI, $COL_DISPLAY_NAME, $COL_LYRICS FROM $TABLE_TRACKS " +
                    "WHERE $COL_LYRICS_SOURCE = 'embedded' AND $COL_LYRICS_FORMAT = 'lrc-line'",
                null,
            ).use { cursor ->
                buildList { while (cursor.moveToNext()) add(listOf(cursor.getString(0), cursor.getString(1), cursor.getString(2).orEmpty(), cursor.getString(3).orEmpty())) }
            }
        }
        val fixed = rows.mapNotNull { (id, uri, name, old) ->
            val fresh = runCatching { readEmbeddedLyrics(Uri.parse(uri), name) }.getOrNull() ?: return@mapNotNull null
            if (fresh == old || detectLyricsFormat(fresh) == "lrc-line") null else id to fresh
        }
        if (fixed.isNotEmpty()) mutex.withLock {
            fixed.forEach { (id, raw) -> runCatching { storeEmbeddedLyrics(id, raw) } }
            refreshLocked()
        }
        prefs.edit().putBoolean("sylt_lines", true).apply()
    }

    /** 以前导入时没读出时长的本地曲目（多是浮点 WAV），重新算一次补上 */
    private suspend fun repairMissingDurations() {
        val rows = mutex.withLock {
            helper.readableDatabase.rawQuery(
                "SELECT $COL_ID, $COL_URI FROM $TABLE_TRACKS WHERE $COL_DURATION <= 0",
                null,
            ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0) to cursor.getString(1)) } }
        }.filter { (_, uri) -> (uri.startsWith("content://") || uri.startsWith("file://")) && '#' !in uri }
        if (rows.isEmpty()) return
        val fixed = rows.mapNotNull { (id, uri) ->
            runCatching { audioDurationMs(Uri.parse(uri)) }.getOrNull()?.takeIf { it > 0L }?.let { id to it }
        }
        if (fixed.isEmpty()) return
        mutex.withLock {
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                fixed.forEach { (id, duration) ->
                    db.update(TABLE_TRACKS, ContentValues().apply { put(COL_DURATION, duration) }, "$COL_ID = ?", arrayOf(id))
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            refreshLocked()
        }
    }

    suspend fun repairMisreadTags(): Int = withContext(Dispatchers.IO) {
        data class Row(val id: String, val uri: String, val name: String, val values: List<String?>)
        val rows = mutex.withLock {
            helper.readableDatabase.rawQuery(
                "SELECT $COL_ID, $COL_URI, $COL_DISPLAY_NAME, $COL_TITLE, $COL_ARTIST, $COL_ALBUM, $COL_ALBUM_ARTIST FROM $TABLE_TRACKS",
                null,
            ).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        val values = (3..6).map { if (cursor.isNull(it)) null else cursor.getString(it) }
                        if (values.any(TagCharset::looksMojibake)) {
                            add(Row(cursor.getString(0), cursor.getString(1), cursor.getString(2).orEmpty(), values))
                        }
                    }
                }
            }
        }.filterNot { it.uri.startsWith("ncm://") || it.uri.startsWith("sc://") }
        if (rows.isEmpty()) return@withContext 0
        val fixed = rows.mapNotNull { row ->
            val read = runCatching { readMetadata(Uri.parse(row.uri), row.name) }.getOrNull()
            val fresh = if (read != null) listOf(read.title, read.artist, read.album, read.albumArtist) else TagCharset.repair(row.values)
            val next = row.values.mapIndexed { i, old -> if (TagCharset.looksMojibake(old)) fresh[i]?.takeUnless(TagCharset::looksMojibake) ?: old else old }
            if (next == row.values) null else row.id to next
        }
        if (fixed.isEmpty()) return@withContext 0
        mutex.withLock {
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                fixed.forEach { (id, values) ->
                    db.update(TABLE_TRACKS, ContentValues().apply {
                        values[0]?.let { put(COL_TITLE, it) }
                        values[1]?.let { put(COL_ARTIST, it) }
                        values[2]?.let { put(COL_ALBUM, it) }
                        put(COL_ALBUM_ARTIST, values[3])
                    }, "$COL_ID = ?", arrayOf(id))
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            refreshLocked()
        }
        fixed.size
    }

    private fun readAiffMetadata(uri: Uri, fallbackName: String): Metadata? {
        if (!canReadDirectly(uri)) return null
        val tags = openAudio(uri)?.use { com.olbyine.music.playback.AiffTags.read(it.buffered()) } ?: return null
        val fromName = parseFileName(fallbackName)
        return Metadata(
            title = tags.title?.takeIf(String::isNotBlank) ?: fromName.title.ifBlank { fallbackName.substringBeforeLast('.') },
            artist = tags.artist?.takeIf(String::isNotBlank) ?: fromName.artist ?: "未知艺术家",
            album = tags.album?.takeIf(String::isNotBlank) ?: "未知专辑",
            durationMs = tags.format?.durationMs ?: 0L,
            picture = tags.picture,
            trackNumber = tags.track.takeIf { it > 0 } ?: fromName.track ?: 0,
            discNumber = (tags.disc.takeIf { it > 0 } ?: fromName.disc ?: 0).coerceIn(0, 999),
            year = tags.year,
            albumArtist = tags.albumArtist,
            composer = tags.composer,
            sampleRate = tags.format?.sampleRate ?: 0,
            bitsPerSample = tags.format?.bits ?: 0,
            bitrate = tags.format?.let { it.sampleRate * it.bytesPerFrame * 8 } ?: 0,
            hasVideo = false,
            embeddedLyrics = runCatching { readEmbeddedLyrics(uri, fallbackName) }.getOrNull(),
        )
    }
    private fun leadingNumber(value: String?): Int? = value?.let { Regex("^\\s*(\\d{1,4})").find(it)?.groupValues?.get(1)?.toIntOrNull() }
        ?.takeIf { it > 0 }

    private data class NameParts(val title: String, val artist: String?, val track: Int?, val disc: Int?)

    private fun parseFileName(name: String): NameParts {
        var base = name.substringBeforeLast('.').trim()
        var track: Int? = null
        var disc: Int? = null
        Regex("^[\\[(]?(?:(\\d{1,2})[-.](\\d{1,3})|(\\d{1,3}))[\\])]?(?:\\s*[-._]\\s*|\\s+)(?=\\S)").find(base)?.let { match ->
            if (match.groupValues[2].isNotEmpty()) {
                disc = match.groupValues[1].toIntOrNull()
                track = match.groupValues[2].toIntOrNull()
            } else {
                track = match.groupValues[3].toIntOrNull()
            }
            base = base.substring(match.range.last + 1).trim()
        }
        val parts = base.split(Regex("\\s+[-–—]\\s+"), limit = 2)
        return if (parts.size == 2) NameParts(parts[1].trim(), parts[0].trim().takeIf(String::isNotBlank), track, disc)
        else NameParts(base, null, track, disc)
    }

    private fun storeEmbeddedLyrics(id: String, raw: String) {
        if (raw.isBlank()) return
        writeLyricsLocked(id, StoredLyrics(
            lyrics = raw,
            source = "embedded",
            format = detectLyricsFormat(raw),
            confidence = 1.0,
        ))
    }

    private fun readEmbeddedLyrics(uri: Uri, name: String): String? {
        remoteAudio.get()?.let { remote ->
            return EmbeddedLyrics.read(name, open = { remote.stream() }, remote = remote)
        }
        if (uri.scheme != "content" && uri.scheme != "file") return null
        val resolver = context.contentResolver
        return EmbeddedLyrics.read(
            name,
            open = { resolver.openInputStream(uri) },
            channel = {
                resolver.openFileDescriptor(uri, "r")?.let { descriptor ->
                    val stream = android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor)
                    stream.channel
                }
            },
        )
    }
    private fun lacksLyrics(id: String): Boolean = helper.readableDatabase.rawQuery(
        "SELECT $COL_LYRICS, $COL_WORD_LYRICS, $COL_LYRICS_INSTRUMENTAL FROM $TABLE_TRACKS WHERE $COL_ID = ?",
        arrayOf(id),
    ).use { cursor ->
        cursor.moveToFirst() && cursor.getString(0).isNullOrBlank() &&
            cursor.getString(1).isNullOrBlank() && cursor.getInt(2) == 0
    }

    private fun importSidecarIfMissing(audioUri: Uri, raw: String) {
        val id = sha256(audioUri.toString())
        if (!lacksLyrics(id)) return
        require(LyricsParser.parse(raw).lines.isNotEmpty()) { "未解析到有效歌词内容" }
        writeLyricsLocked(id, StoredLyrics(
            lyrics = raw,
            source = "local",
            format = detectLyricsFormat(raw),
            confidence = 1.0,
        ))
    }

    private fun isSupportedLyrics(name: String?): Boolean =
        name?.substringAfterLast('.', "")?.lowercase(Locale.ROOT) in LYRIC_EXTENSIONS

    private fun lyricPriority(name: String?): Int = when (
        name?.substringAfterLast('.', "")?.lowercase(Locale.ROOT)
    ) {
        "ttml" -> 0
        "yrc", "elrc" -> 1
        else -> 2
    }

    private fun baseName(name: String?): String = name.orEmpty().substringBeforeLast('.')

    private fun displayName(uri: Uri): String {
        if (uri.scheme == "file") return uri.lastPathSegment ?: "音频文件"
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
            }
        }.getOrNull()?.takeIf(String::isNotBlank) ?: uri.lastPathSegment ?: "音频文件"
    }

    private fun querySize(uri: Uri): Long {
        if (uri.scheme == "file") return uri.path?.let(::File)?.length() ?: 0L
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else 0L
            }
        }.getOrNull() ?: 0L
    }

    private fun readTextLimited(uri: Uri): String {
        if (isWebUri(uri)) {
            val request = okhttp3.Request.Builder().url(uri.toString())
                .apply { remoteHeaders(uri.toString()).forEach { (name, value) -> header(name, value) } }
                .build()
            return RemoteHttp.call(request) { response ->
                if (!response.isSuccessful) throw java.io.IOException("服务器返回 HTTP ${response.code}")
                readTextLimited(response.body?.byteStream() ?: throw java.io.IOException("没有返回内容"))
            }
        }
        return readTextLimited(context.contentResolver.openInputStream(uri) ?: error("无法打开文件"))
    }

    private fun readTextLimited(stream: java.io.InputStream): String {
        val output = ByteArrayOutputStream()
        stream.use { input ->
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= MAX_LYRIC_BYTES) { "歌词文件过大" }
                output.write(buffer, 0, count)
            }
        }
        val bytes = output.toByteArray()
        return when {
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                bytes.copyOfRange(2, bytes.size).toString(Charsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                bytes.copyOfRange(2, bytes.size).toString(Charsets.UTF_16BE)
            else -> decodeText(bytes)
        }
    }

    private fun decodeText(bytes: ByteArray): String {
        val utf8 = runCatching {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        }.getOrNull()
        return (utf8 ?: bytes.toString(Charset.forName("GB18030"))).removePrefix("\uFEFF")
    }

    private fun writeLyricsLocked(id: String, lyrics: StoredLyrics) {
        val values = ContentValues().apply {
            put(COL_LYRICS, lyrics.lyrics.takeIf(String::isNotBlank))
            put(COL_WORD_LYRICS, lyrics.wordLyrics.takeIf(String::isNotBlank))
            put(COL_TRANSLATION_LYRICS, lyrics.translationLyrics.takeIf(String::isNotBlank))
            put(COL_ROMAN_LYRICS, lyrics.romanLyrics.takeIf(String::isNotBlank))
            put(COL_LYRICS_SOURCE, lyrics.source)
            put(COL_LYRICS_FORMAT, lyrics.format)
            lyrics.confidence?.let { put(COL_LYRICS_CONFIDENCE, it) }
                ?: putNull(COL_LYRICS_CONFIDENCE)
            put(COL_LYRICS_INSTRUMENTAL, if (lyrics.instrumental) 1 else 0)
            put(COL_LYRICS_LOOKUP_AT, System.currentTimeMillis())
            put(COL_LYRICS_LOOKUP_STATUS, "matched")
        }
        check(helper.writableDatabase.update(TABLE_TRACKS, values, "$COL_ID = ?", arrayOf(id)) == 1) {
            "歌曲不存在"
        }
    }

    private fun detectLyricsFormat(raw: String): String = when {
        raw.contains("<tt", ignoreCase = true) -> "ttml"
        Regex("(?m)^\\s*\\[\\d+,\\d+]\\(\\d+,\\d+").containsMatchIn(raw) -> "yrc"
        Regex("(?m)^\\s*\\[\\d+,\\d+].*\\(\\d+,\\d+\\)\\s*$|LyricContent=").containsMatchIn(raw) -> "qrc"
        Regex("<\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?>").containsMatchIn(raw) -> "enhanced-lrc"
        Regex("\\[\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?]").containsMatchIn(raw) -> "lrc-line"
        else -> "plain"
    }

    private fun matchLyricsToTrack(fileName: String, tracks: List<Track>): Track? {
        val key = normalizedName(fileName.substringBeforeLast('.'))
        return tracks.firstOrNull { normalizedName(it.displayName.substringBeforeLast('.')) == key }
            ?: tracks.firstOrNull { normalizedName(it.title) == key }
    }

    private fun normalizedName(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace(Regex("[\\s_\\-–—.·]+"), "")

    private fun storeUserCover(raw: ByteArray): String? {
        val bytes = shrinkCover(raw) ?: return null
        val directory = File(context.filesDir, USER_COVERS).apply { mkdirs() }
        val file = File(directory, sha256Bytes(bytes) + ".cover")
        if (!file.exists() || file.length() != bytes.size.toLong()) file.writeBytes(bytes)
        return file.absolutePath
    }

    suspend fun dropStoredCovers(): Long = withContext(Dispatchers.IO) {
        mutex.withLock {
            val directory = File(context.filesDir, "covers")
            val extracted = directory.listFiles()?.filter { it.isFile }.orEmpty()
            if (extracted.isEmpty()) return@withLock 0L
            val db = helper.writableDatabase
            var freed = 0L
            extracted.forEach { file ->
                db.update(
                    TABLE_TRACKS,
                    ContentValues().apply { putNull(COL_COVER) },
                    "$COL_COVER = ?",
                    arrayOf(file.absolutePath),
                )
                freed += file.length()
                file.delete()
            }
            directory.delete()
            refreshLocked()
            freed
        }
    }

    fun storedCoverBytes(): Long = File(context.filesDir, "covers")
        .walkTopDown()
        .filter { it.isFile }
        .sumOf { it.length() }

    private fun sha256Bytes(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { "%02x".format(it) }

    private fun deleteUnusedCover(path: String) {
        val inUse = queryAll().any { it.coverPath == path }
        if (!inUse) File(path).delete()
    }

    private fun playlistName(name: String): String = name.trim().also {
        require(it.isNotEmpty() && it.length <= 80) { "歌单名称须为 1 到 80 个字符" }
    }

    private fun requirePlaylistExists(db: SQLiteDatabase, id: String) {
        check(db.rawQuery(
            "SELECT 1 FROM $TABLE_PLAYLISTS WHERE $COL_ID = ? LIMIT 1",
            arrayOf(id),
        ).use { it.moveToFirst() }) { "歌单不存在" }
    }

    private fun trackExists(db: SQLiteDatabase, id: String): Boolean = db.rawQuery(
        "SELECT 1 FROM $TABLE_TRACKS WHERE $COL_ID = ? LIMIT 1",
        arrayOf(id),
    ).use { it.moveToFirst() }

    private fun requirePlaylistUpdate(id: String, values: ContentValues) {
        check(helper.writableDatabase.update(
            TABLE_PLAYLISTS,
            values,
            "$COL_ID = ?",
            arrayOf(id),
        ) == 1) { "歌单不存在" }
    }

    private fun touchPlaylist(db: SQLiteDatabase, id: String) {
        db.update(
            TABLE_PLAYLISTS,
            ContentValues().apply { put(COL_UPDATED_AT, System.currentTimeMillis()) },
            "$COL_ID = ?",
            arrayOf(id),
        )
    }

    private fun playlistTrackIds(db: SQLiteDatabase, id: String): List<String> = db.query(
        TABLE_PLAYLIST_TRACKS,
        arrayOf(COL_TRACK_ID),
        "$COL_PLAYLIST_ID = ?",
        arrayOf(id),
        null,
        null,
        "$COL_SORT_ORDER ASC, $COL_TRACK_ID ASC",
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) } }

    private fun queryPlaylists(): List<Playlist> {
        val db = helper.readableDatabase
        return db.query(
            TABLE_PLAYLISTS,
            null,
            null,
            null,
            null,
            null,
            "$COL_SORT_ORDER ASC, $COL_CREATED_AT ASC",
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getString(cursor.getColumnIndexOrThrow(COL_ID))
                    add(Playlist(
                        id = id,
                        name = cursor.getString(cursor.getColumnIndexOrThrow(COL_NAME)),
                        trackIds = playlistTrackIds(db, id),
                        createdAt = cursor.getLong(cursor.getColumnIndexOrThrow(COL_CREATED_AT)),
                        updatedAt = cursor.getLong(cursor.getColumnIndexOrThrow(COL_UPDATED_AT)),
                    ))
                }
            }
        }
    }

    private fun refreshLocked() {
        _tracks.value = queryAll()
        _streamedTracks.value = queryStreamed()
        _playlists.value = queryPlaylists()
        _lyricsRevision.value = _lyricsRevision.value + 1
    }

    suspend fun lyricsText(id: String): StoredLyricsText? = withContext(Dispatchers.IO) {
        helper.readableDatabase.query(
            TABLE_TRACKS,
            arrayOf(COL_LYRICS, COL_WORD_LYRICS, COL_TRANSLATION_LYRICS, COL_ROMAN_LYRICS),
            "$COL_ID = ?",
            arrayOf(id),
            null,
            null,
            null,
        ).use { cursor ->
            if (!cursor.moveToFirst()) null
            else StoredLyricsText(
                lines = cursor.getString(0),
                words = cursor.getString(1),
                translation = cursor.getString(2),
                romanization = cursor.getString(3),
            )
        }
    }

    private fun queryTracks(where: String): List<Track> = helper.readableDatabase.rawQuery(
        "SELECT $COL_ID, $COL_URI, $COL_TITLE, $COL_ARTIST, $COL_ALBUM, $COL_DURATION, $COL_DISPLAY_NAME, " +
            "$COL_MIME, $COL_SIZE, $COL_COVER, $COL_LYRICS_SOURCE, $COL_LYRICS_FORMAT, $COL_LYRICS_CONFIDENCE, " +
            "$COL_LYRICS_INSTRUMENTAL, $COL_LYRICS_LOOKUP_AT, $COL_LYRICS_LOOKUP_STATUS, $COL_FAVORITE, " +
            "$COL_ADDED_AT, $COL_FOLDER_ID, $COL_FOLDER_PATH, $COL_TRACK_NUMBER, $COL_DISC_NUMBER, $COL_YEAR, " +
            "$COL_ALBUM_ARTIST, $COL_COMPOSER, $COL_COMPOSER_CREDIT, $COL_PLAY_COUNT, $COL_LAST_PLAYED, $COL_SAMPLE_RATE, $COL_BITS_PER_SAMPLE, $COL_BITRATE, " +
            "$COL_ARTWORK_URL, $COL_CUE_START, $COL_CUE_END, $COL_EDITED_AT, " +
            "(COALESCE(length($COL_LYRICS), 0) > 0 OR COALESCE(length($COL_WORD_LYRICS), 0) > 0) AS $COL_HAS_LYRICS " +
            "FROM $TABLE_TRACKS WHERE $where ORDER BY $COL_ADDED_AT DESC",
        null,
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.toTrack()) } }

    private fun queryAll(): List<Track> = queryTracks("$COL_STREAMED = 0")

    private fun queryStreamed(): List<Track> = queryTracks("$COL_STREAMED = 1")

    private fun Cursor.optionalString(column: String): String? =
        getColumnIndex(column).takeIf { it >= 0 }?.let(::getString)

    private fun Cursor.optionalLong(column: String): Long =
        getColumnIndex(column).takeIf { it >= 0 }?.let { if (isNull(it)) 0L else getLong(it) } ?: 0L

    private fun Cursor.toTrack() = Track(
        id = getString(getColumnIndexOrThrow(COL_ID)),
        uri = getString(getColumnIndexOrThrow(COL_URI)),
        title = getString(getColumnIndexOrThrow(COL_TITLE)),
        artist = getString(getColumnIndexOrThrow(COL_ARTIST)),
        album = getString(getColumnIndexOrThrow(COL_ALBUM)),
        durationMs = getLong(getColumnIndexOrThrow(COL_DURATION)),
        displayName = getString(getColumnIndexOrThrow(COL_DISPLAY_NAME)),
        mimeType = getString(getColumnIndexOrThrow(COL_MIME)),
        sizeBytes = getLong(getColumnIndexOrThrow(COL_SIZE)),
        coverPath = getString(getColumnIndexOrThrow(COL_COVER)),
        lyrics = optionalString(COL_LYRICS),
        wordLyrics = optionalString(COL_WORD_LYRICS),
        translationLyrics = optionalString(COL_TRANSLATION_LYRICS),
        romanLyrics = optionalString(COL_ROMAN_LYRICS),
        storedLyrics = getColumnIndex(COL_HAS_LYRICS).takeIf { it >= 0 }?.let { getInt(it) != 0 } ?: false,
        lyricsSource = getString(getColumnIndexOrThrow(COL_LYRICS_SOURCE)),
        lyricsFormat = getString(getColumnIndexOrThrow(COL_LYRICS_FORMAT)),
        lyricsConfidence = getColumnIndexOrThrow(COL_LYRICS_CONFIDENCE).let { index ->
            if (isNull(index)) null else getDouble(index)
        },
        lyricsInstrumental = getInt(getColumnIndexOrThrow(COL_LYRICS_INSTRUMENTAL)) != 0,
        lyricsLookupAt = getLong(getColumnIndexOrThrow(COL_LYRICS_LOOKUP_AT)),
        lyricsLookupStatus = getString(getColumnIndexOrThrow(COL_LYRICS_LOOKUP_STATUS)),
        favorite = getInt(getColumnIndexOrThrow(COL_FAVORITE)) != 0,
        addedAt = getLong(getColumnIndexOrThrow(COL_ADDED_AT)),
        folderId = getString(getColumnIndexOrThrow(COL_FOLDER_ID)),
        folderPath = getString(getColumnIndexOrThrow(COL_FOLDER_PATH)),
        trackNumber = getInt(getColumnIndexOrThrow(COL_TRACK_NUMBER)),
        discNumber = getInt(getColumnIndexOrThrow(COL_DISC_NUMBER)),
        year = getInt(getColumnIndexOrThrow(COL_YEAR)),
        albumArtist = getString(getColumnIndexOrThrow(COL_ALBUM_ARTIST)),
        composer = optionalString(COL_COMPOSER)?.takeIf { it.isNotBlank() && it != "?" },
        composerCredit = optionalString(COL_COMPOSER_CREDIT),
        playCount = getInt(getColumnIndexOrThrow(COL_PLAY_COUNT)),
        lastPlayedAt = getLong(getColumnIndexOrThrow(COL_LAST_PLAYED)),
        sampleRate = getInt(getColumnIndexOrThrow(COL_SAMPLE_RATE)),
        bitsPerSample = getInt(getColumnIndexOrThrow(COL_BITS_PER_SAMPLE)),
        bitrate = getInt(getColumnIndexOrThrow(COL_BITRATE)),
        artworkUrl = optionalString(COL_ARTWORK_URL),
        cueStartMs = optionalLong(COL_CUE_START),
        cueEndMs = optionalLong(COL_CUE_END),
        editedAt = optionalLong(COL_EDITED_AT),
    )

    private fun migrateRecoveredAudioIfNeeded() {
        val count = helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM $TABLE_TRACKS", null)
            .use { cursor -> cursor.moveToFirst(); cursor.getLong(0) }
        if (count != 0L) return
        val legacy = File(context.filesDir, LEGACY_AUDIO_DIR)
        legacy.listFiles()?.filter(File::isFile)?.forEach { file ->
            runCatching { importOne(Uri.fromFile(file), persistPermission = false) }
        }
    }

    private data class Metadata(
        val title: String,
        val artist: String,
        val album: String,
        val durationMs: Long,
        val picture: ByteArray?,
        val trackNumber: Int = 0,
        val discNumber: Int = 0,
        val year: Int = 0,
        val albumArtist: String? = null,
        val composer: String? = null,
        val sampleRate: Int = 0,
        val bitsPerSample: Int = 0,
        val bitrate: Int = 0,
        val hasVideo: Boolean = false,
    val embeddedLyrics: String? = null,
        /** FFmpeg 读出的真实编码，存进 mime 列（文件扩展名常常和内容对不上） */
        val codecMime: String? = null,
    )

    private class MusicDatabase(context: Context) :
        SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {
        override fun onConfigure(db: SQLiteDatabase) {
            super.onConfigure(db)
            db.setForeignKeyConstraintsEnabled(true)
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE $TABLE_TRACKS (
                    $COL_ID TEXT PRIMARY KEY NOT NULL,
                    $COL_URI TEXT UNIQUE NOT NULL,
                    $COL_TITLE TEXT NOT NULL,
                    $COL_ARTIST TEXT NOT NULL,
                    $COL_ALBUM TEXT NOT NULL,
                    $COL_DURATION INTEGER NOT NULL,
                    $COL_DISPLAY_NAME TEXT NOT NULL,
                    $COL_MIME TEXT,
                    $COL_SIZE INTEGER NOT NULL,
                    $COL_COVER TEXT,
                    $COL_LYRICS TEXT,
                    $COL_WORD_LYRICS TEXT,
                    $COL_TRANSLATION_LYRICS TEXT,
                    $COL_ROMAN_LYRICS TEXT,
                    $COL_LYRICS_SOURCE TEXT,
                    $COL_LYRICS_FORMAT TEXT,
                    $COL_LYRICS_CONFIDENCE REAL,
                    $COL_LYRICS_INSTRUMENTAL INTEGER NOT NULL DEFAULT 0,
                    $COL_LYRICS_LOOKUP_AT INTEGER NOT NULL DEFAULT 0,
                    $COL_LYRICS_LOOKUP_STATUS TEXT,
                    $COL_FAVORITE INTEGER NOT NULL DEFAULT 0,
                    $COL_ADDED_AT INTEGER NOT NULL,
                    $COL_FOLDER_ID TEXT,
                    $COL_FOLDER_PATH TEXT,
                    $COL_STREAMED INTEGER NOT NULL DEFAULT 0,
                    $COL_ARTWORK_URL TEXT,
                    $COL_CUE_START INTEGER NOT NULL DEFAULT 0,
                    $COL_CUE_END INTEGER NOT NULL DEFAULT 0,
                    $COL_EDITED_AT INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent(),
            )
            addTagColumns(db)
            db.execSQL("CREATE INDEX tracks_artist ON $TABLE_TRACKS($COL_ARTIST)")
            db.execSQL("CREATE INDEX tracks_album ON $TABLE_TRACKS($COL_ALBUM)")
            db.execSQL("CREATE INDEX tracks_folder ON $TABLE_TRACKS($COL_FOLDER_ID)")
            createPlaylistTables(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_WORD_LYRICS TEXT")
                db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_TRANSLATION_LYRICS TEXT")
                db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_ROMAN_LYRICS TEXT")
                db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_LYRICS_SOURCE TEXT")
                db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_LYRICS_FORMAT TEXT")
                db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_LYRICS_CONFIDENCE REAL")
                db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_LYRICS_INSTRUMENTAL INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_LYRICS_LOOKUP_AT INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_LYRICS_LOOKUP_STATUS TEXT")
                db.execSQL("UPDATE $TABLE_TRACKS SET $COL_LYRICS_SOURCE = 'existing', $COL_LYRICS_FORMAT = 'unknown', $COL_LYRICS_LOOKUP_STATUS = 'matched' WHERE $COL_LYRICS IS NOT NULL")
            }
            if (oldVersion < 3) {
                db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_FOLDER_ID TEXT")
                db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_FOLDER_PATH TEXT")
                db.execSQL("CREATE INDEX tracks_folder ON $TABLE_TRACKS($COL_FOLDER_ID)")
                createPlaylistTables(db)
            }
            if (oldVersion < 4) addTagColumns(db)
            if (oldVersion == 4) db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_COMPOSER TEXT")
            if (oldVersion in 4..7) db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_COMPOSER_CREDIT TEXT")
            if (oldVersion in 5..7) db.execSQL("UPDATE $TABLE_TRACKS SET $COL_COMPOSER = NULL")
            if (oldVersion < 9) {
                db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_STREAMED INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_ARTWORK_URL TEXT")
            }
            if (oldVersion < 10) {
                db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_CUE_START INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_CUE_END INTEGER NOT NULL DEFAULT 0")
            }
            if (oldVersion < 11) {
                db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_EDITED_AT INTEGER NOT NULL DEFAULT 0")
            }
        }

        private fun addTagColumns(db: SQLiteDatabase) {
            db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_TRACK_NUMBER INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_DISC_NUMBER INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_YEAR INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_ALBUM_ARTIST TEXT")
            db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_PLAY_COUNT INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_LAST_PLAYED INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_SAMPLE_RATE INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_BITS_PER_SAMPLE INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_BITRATE INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_TAGS_SCANNED INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_COMPOSER TEXT")
            db.execSQL("ALTER TABLE $TABLE_TRACKS ADD COLUMN $COL_COMPOSER_CREDIT TEXT")
        }

        private fun createPlaylistTables(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE $TABLE_PLAYLISTS (
                    $COL_ID TEXT PRIMARY KEY NOT NULL,
                    $COL_NAME TEXT NOT NULL,
                    $COL_SORT_ORDER INTEGER NOT NULL,
                    $COL_CREATED_AT INTEGER NOT NULL,
                    $COL_UPDATED_AT INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE $TABLE_PLAYLIST_TRACKS (
                    $COL_PLAYLIST_ID TEXT NOT NULL REFERENCES $TABLE_PLAYLISTS($COL_ID) ON DELETE CASCADE,
                    $COL_TRACK_ID TEXT NOT NULL REFERENCES $TABLE_TRACKS($COL_ID) ON DELETE CASCADE,
                    $COL_SORT_ORDER INTEGER NOT NULL,
                    PRIMARY KEY ($COL_PLAYLIST_ID, $COL_TRACK_ID)
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX playlist_tracks_order ON $TABLE_PLAYLIST_TRACKS($COL_PLAYLIST_ID, $COL_SORT_ORDER)",
            )
        }
    }

    internal companion object {
        const val KEY_WHOLE = "whole"
        const val KEY_PARTS = "parts"
        const val DATABASE_NAME = "olbyine_native.db"
        const val DATABASE_VERSION = 11
        const val TABLE_TRACKS = "tracks"
        const val TABLE_PLAYLISTS = "playlists"
        const val TABLE_PLAYLIST_TRACKS = "playlist_tracks"
        const val COL_ID = "id"
        const val COL_URI = "uri"
        const val COL_TITLE = "title"
        const val COL_ARTIST = "artist"
        const val COL_ALBUM = "album"
        const val COL_DURATION = "duration_ms"
        const val COL_DISPLAY_NAME = "display_name"
        const val COL_MIME = "mime_type"
        const val COL_SIZE = "size_bytes"
        const val COL_COVER = "cover_path"
        const val COL_LYRICS = "lyrics"
        const val COL_WORD_LYRICS = "word_lyrics"
        const val COL_TRANSLATION_LYRICS = "translation_lyrics"
        const val COL_ROMAN_LYRICS = "roman_lyrics"
        const val COL_LYRICS_SOURCE = "lyrics_source"
        const val COL_LYRICS_FORMAT = "lyrics_format"
        const val COL_LYRICS_CONFIDENCE = "lyrics_confidence"
        const val COL_LYRICS_INSTRUMENTAL = "lyrics_instrumental"
        const val COL_LYRICS_LOOKUP_AT = "lyrics_lookup_at"
        const val COL_LYRICS_LOOKUP_STATUS = "lyrics_lookup_status"
        const val COL_FAVORITE = "favorite"
        const val COL_ADDED_AT = "added_at"
        const val COL_FOLDER_ID = "folder_id"
        const val COL_FOLDER_PATH = "folder_path"
        const val COL_HAS_LYRICS = "has_lyrics_text"
        const val COL_TRACK_NUMBER = "track_number"
        const val COL_DISC_NUMBER = "disc_number"
        const val COL_YEAR = "year"
        const val COL_ALBUM_ARTIST = "album_artist"
        const val COL_COMPOSER = "composer"
        const val COL_COMPOSER_CREDIT = "composer_credit"
        const val COL_PLAY_COUNT = "play_count"
        const val COL_LAST_PLAYED = "last_played_at"
        const val COL_SAMPLE_RATE = "sample_rate"
        const val COL_BITS_PER_SAMPLE = "bits_per_sample"
        const val COL_BITRATE = "bitrate"
        const val COL_TAGS_SCANNED = "tags_scanned"
        const val COL_STREAMED = "streamed"
        const val COL_ARTWORK_URL = "artwork_url"
        const val COL_CUE_START = "cue_start_ms"
        const val COL_CUE_END = "cue_end_ms"
        /** 用户手动改过歌曲信息 / 封面的时间，0 = 没改过 */
        const val COL_EDITED_AT = "edited_at"
        const val IMPORT_PARALLELISM = 4
        const val REMOTE_PARALLELISM = 8
        const val IMPORT_BATCH = 64
        const val COL_PLAYLIST_ID = "playlist_id"
        const val COL_TRACK_ID = "track_id"
        const val COL_NAME = "name"
        const val COL_SORT_ORDER = "sort_order"
        const val COL_CREATED_AT = "created_at"
        const val COL_UPDATED_AT = "updated_at"
        const val LEGACY_AUDIO_DIR = "olbyine-music"
        const val MAX_COVER_BYTES = 8 * 1024 * 1024
        const val USER_COVERS = "user-covers"
        const val UNKNOWN_ARTIST = "未知艺术家"
        const val UNKNOWN_ALBUM = "未知专辑"
        const val COVER_EDGE = 1024
        const val COVER_QUALITY = 88
        const val COVER_COMPACT_BYTES = 256 * 1024
        const val MAX_LYRIC_BYTES = 4 * 1024 * 1024

        val LYRIC_EXTENSIONS = setOf("lrc", "elrc", "yrc", "ttml")

        val AUDIO_EXTENSIONS = setOf(
            "mp3", "m4a", "mp4", "aac", "flac", "ogg", "oga", "opus", "wav", "wave", "aif", "aiff",
            "amr", "3gp", "ac3", "ec3", "mka", "webm", "alac", "ape", "wv", "dsf", "dff", "iso",
            // 下面这些由 FFmpeg 解码
            "tta", "tak", "mpc", "mp+", "mpp", "wma", "asf", "ra", "rma", "eac3", "dts", "dtshd", "dtsma",
            "thd", "mlp", "truehd", "mp2", "m1a", "m2a", "mpa", "mp1", "adts", "awb", "caf", "w64", "au", "snd",
            "m4b", "3g2", "bwf", "rf64",
        ) + com.olbyine.music.playback.FfmpegAudio.EXTENSIONS

        /** 这些封装可能只有音轨；系统常一律报成视频类型，导入时再按有没有画面过滤 */
        private val AUDIO_ONLY_CAPABLE = setOf("mp4", "3gp", "3g2", "webm", "m4b")

        private val VIDEO_CONTAINERS = setOf("mp4", "3gp", "webm", "mkv", "mov", "avi", "flv", "ts", "m4v")

        internal fun shrinkCover(raw: ByteArray): ByteArray? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            if (raw.size <= COVER_COMPACT_BYTES && longest <= COVER_EDGE) return raw
            var sample = 1
            while (longest / (sample * 2) >= COVER_EDGE) sample *= 2
            val decoded = BitmapFactory.decodeByteArray(
                raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: return null
            val ratio = minOf(1f, COVER_EDGE.toFloat() / maxOf(decoded.width, decoded.height))
            val scaled = if (ratio in 0f..0.999f) Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * ratio).roundToInt().coerceAtLeast(1),
                (decoded.height * ratio).roundToInt().coerceAtLeast(1),
                true,
            ) else decoded
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, COVER_QUALITY, out)
            if (scaled !== decoded) scaled.recycle()
            decoded.recycle()
            return out.toByteArray().takeIf { it.isNotEmpty() }?.takeIf { it.size < raw.size } ?: raw
        }

        fun isSupportedAudio(name: String?, mime: String?): Boolean {
            val type = mime.orEmpty().lowercase(Locale.ROOT)
            val extension = name?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
            // .ogg / .wma / .asf / .rm 这类也常被系统标成视频类型
            if (type.startsWith("video/")) return extension in AUDIO_ONLY_CAPABLE || extension in com.olbyine.music.playback.FfmpegAudio.EXTENSIONS
            if (type.startsWith("audio/")) return true
            // .raw / .dsp / .bank 这类扩展名也可能是照片、文档，类型明确不是音频的不要
            if (type.startsWith("image/") || type.startsWith("text/")) return false
            return extension in AUDIO_EXTENSIONS && (extension !in VIDEO_CONTAINERS || type.isEmpty() || type == "application/octet-stream")
        }

        fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}
