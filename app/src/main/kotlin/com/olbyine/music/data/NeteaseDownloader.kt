package com.olbyine.music.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

data class NeteaseDownloadInfo(
    val url: String,
    val type: String,
    val sizeBytes: Long,
    val bitrate: Int,
    val level: String,
    val coverUrl: String = "",
)

data class DownloadedSong(
    val fileName: String,
    val folder: String,
    val bytes: Long,
    val level: String,
    val lyricsSaved: Boolean,
    val audioUri: String,
    val lyricsUri: String?,
    val coverUri: String?,
    val tagged: Boolean = false,
    val coverEmbedded: Boolean = false,
    val folderUri: String? = null,
)

class NeteaseDownloader(private val context: Context, private val location: DownloadLocation) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun download(
        song: NeteaseSong,
        info: NeteaseDownloadInfo,
        lyrics: StoredLyrics?,
        saveLyrics: Boolean,
        saveCover: Boolean,
        onProgress: (Long, Long) -> Unit,
    ): DownloadedSong = withContext(Dispatchers.IO) {
        val tree = location.open()
        val extension = extensionFor(info)
        val extras = saveLyrics || saveCover
        val base = baseName(song)
        val relative = if (extras) "$FOLDER/$base/" else "$FOLDER/"
        val temp = File(workDir(), "pending-${song.id}.$extension")
        var written = 0L
        var completed = false
        try {
            var skip = if (temp.exists()) temp.length() else 0L
            if (info.sizeBytes > 0L && skip >= info.sizeBytes) {
                temp.delete()
                skip = 0L
            }
            val builder = Request.Builder()
                .url(info.url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            if (skip > 0L) builder.header("Range", "bytes=$skip-")
            builder.build().let { request -> LocalNetwork.guard(request.url.host) { client.newCall(request).execute() } }.use { response ->
                if (!response.isSuccessful) error("下载失败（HTTP ${response.code}）")
                val body = response.body ?: error("下载失败（服务器没有返回内容）")
                val partial = response.code == 206 && skip > 0L
                if (skip > 0L && !partial) {
                    temp.delete()
                    skip = 0L
                }
                val length = body.contentLength().takeIf { it > 0L } ?: 0L
                val total = info.sizeBytes.takeIf { it > 0L }
                    ?: if (partial) (skip + length).takeIf { length > 0L } ?: 0L else length
                written = skip
                if (skip > 0L) onProgress(written, total)
                body.byteStream().use { input ->
                    java.io.FileOutputStream(temp, skip > 0L).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var sinceCheck = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            written += read
                            onProgress(written, total)
                            sinceCheck += read
                            if (sinceCheck >= 256 * 1024) {
                                sinceCheck = 0L
                                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                            }
                        }
                        output.flush()
                    }
                }
            }
            if (written <= 0L) error("下载到的文件是空的")
            val actual = AudioTagWriter.detectExtension(temp, extension)
            val cover = if (info.coverUrl.isNotBlank()) fetchCover(info.coverUrl) else null
            val baseTags = AudioTags(
                title = song.title,
                artist = song.artist,
                album = song.album,
                albumArtist = song.artists.firstOrNull().orEmpty(),
                trackNumber = 0,
                year = 0,
                cover = null,
            )
            val pristine = File(temp.parentFile, temp.name + ".raw")
            val keepPristine = runCatching { temp.copyTo(pristine, overwrite = true); true }.getOrDefault(false)
            fun restore() {
                if (keepPristine) runCatching { pristine.copyTo(temp, overwrite = true) }
            }
            fun embed(bytes: ByteArray?): Boolean {
                restore()
                if (!AudioTagWriter.write(temp, actual, baseTags.copy(cover = bytes))) return false
                return bytes == null || AudioTagWriter.coverSize(temp, actual) > 0
            }
            if (AudioTagWriter.supports(actual)) {
                if (!embed(cover) && cover != null) {
                    val retry = fetchCover(info.coverUrl)
                    if (retry != null && !retry.contentEquals(cover)) embed(retry)
                }
            }
            runCatching { pristine.delete() }
            val tagged = AudioTagWriter.supports(actual) && AudioTagWriter.tagPresent(temp, actual)
            val coverEmbedded = AudioTagWriter.supports(actual) && AudioTagWriter.coverSize(temp, actual) > 0
            val lyricsText = if (saveLyrics && lyrics != null) lyricsText(lyrics) else ""
            val lyricsBytes = lyricsText.toByteArray(Charsets.UTF_8)
            val coverBytes = cover.takeIf { saveCover }
            val audioName: String
            val uri: Uri
            val coverUri: String?
            val lyricsUri: String?
            var songFolder: Uri? = null
            if (tree != null) {
                songFolder = if (extras) tree.folder(base) else null
                val directory = songFolder ?: tree.root
                val saved = try {
                    tree.write(directory, base, actual, mimeFor(actual), replace = false, size = temp.length()) { temp.inputStream() }
                } catch (error: Throwable) {
                    songFolder?.let { runCatching { tree.deleteIfEmpty(it) } }
                    throw error
                }
                audioName = saved.first
                uri = saved.second
                val stem = audioName.substringBeforeLast('.')
                fun aux(extension: String, mime: String, bytes: ByteArray): String? = runCatching {
                    tree.write(directory, stem, extension, mime, replace = true, size = bytes.size.toLong()) { bytes.inputStream() }.second.toString()
                }.getOrNull()
                coverUri = coverBytes?.let { aux("jpg", "image/jpeg", it) }
                lyricsUri = if (lyricsText.isNotBlank()) aux("lrc", MIME_LRC, lyricsBytes) else null
            } else {
                audioName = uniqueName(base, actual, relative)
                uri = publishAudio(temp, audioName, actual, song, relative)
                val stem = audioName.substringBeforeLast('.')
                coverUri = coverBytes?.let { writeAux("$stem.jpg", "image/jpeg", it, relative) }
                lyricsUri = if (lyricsText.isNotBlank()) writeAux("$stem.lrc", MIME_LRC, lyricsBytes, relative) else null
            }
            completed = true
            DownloadedSong(
                fileName = audioName,
                folder = if (tree == null) relative.trimEnd('/') else tree.label + if (extras) "/$base" else "",
                bytes = written,
                level = info.level,
                lyricsSaved = lyricsUri != null,
                audioUri = uri.toString(),
                lyricsUri = lyricsUri,
                coverUri = coverUri,
                tagged = tagged,
                coverEmbedded = coverEmbedded,
                folderUri = songFolder?.toString(),
            )
        } finally {
            if (completed) runCatching { temp.delete() }
            runCatching { File(temp.parentFile, temp.name + ".tag").delete() }
            runCatching { File(temp.parentFile, temp.name + ".bak").delete() }
            runCatching { File(temp.parentFile, temp.name + ".raw").delete() }
        }
    }

    private fun publishAudio(file: File, fileName: String, extension: String, song: NeteaseSong, relative: String): Uri {
        val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val attempts = listOf(
            Triple(files, MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO, true),
            Triple(files, MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO, false),
            Triple(MediaStore.Downloads.EXTERNAL_CONTENT_URI, MediaStore.Files.FileColumns.MEDIA_TYPE_NONE, true),
        )
        var lastError: Throwable? = null
        attempts.forEach { (collection, mediaType, pending) ->
            try {
                return insertAudio(collection, mediaType, pending, file, fileName, extension, song, relative)
            } catch (error: Throwable) {
                lastError = error
            }
        }
        throw lastError ?: IllegalStateException("无法写入下载目录")
    }

    private fun insertAudio(
        collection: Uri,
        mediaType: Int,
        pending: Boolean,
        file: File,
        fileName: String,
        extension: String,
        song: NeteaseSong,
        relative: String,
    ): Uri {
        deleteExisting(collection, fileName, relative)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeFor(extension))
            put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
            put(MediaStore.MediaColumns.TITLE, song.title)
            put(MediaStore.MediaColumns.ARTIST, song.artist)
            put(MediaStore.MediaColumns.ALBUM, song.album)
            put(MediaStore.MediaColumns.DURATION, song.durationMs)
            put(MediaStore.Files.FileColumns.MEDIA_TYPE, mediaType)
            if (pending) put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(collection, values)
            ?: error("无法在下载目录中创建文件")
        try {
            context.contentResolver.openOutputStream(uri)?.use { output ->
                file.inputStream().use { input -> input.copyTo(output, 128 * 1024) }
            } ?: error("无法写入下载文件")
            if (pending) {
                context.contentResolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null,
                )
            }
            val size = context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.SIZE), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L } ?: 0L
            if (size != file.length()) error("写入的文件不完整")
            return uri
        } catch (error: Throwable) {
            runCatching { context.contentResolver.delete(uri, null, null) }
            throw error
        }
    }

    private fun writeAux(displayName: String, mime: String, bytes: ByteArray, relative: String): String? {
        val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val attempts = listOf(
            Triple(files, relative, true),
            Triple(files, relative, false),
            Triple(MediaStore.Downloads.EXTERNAL_CONTENT_URI, relative, true),
        )
        attempts.forEach { (collection, path, pending) ->
            insertAux(collection, displayName, mime, bytes, path, pending)?.let { return it }
        }
        return null
    }

    private fun insertAux(
        collection: Uri,
        displayName: String,
        mime: String,
        bytes: ByteArray,
        relative: String,
        pending: Boolean,
    ): String? = runCatching {
        deleteExisting(collection, displayName, relative)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
            put(MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.Files.FileColumns.MEDIA_TYPE_NONE)
            if (pending) put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(collection, values) ?: return@runCatching null
        context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return@runCatching null
        if (pending) {
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                null,
                null,
            )
        }
        val written = context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.SIZE), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L } ?: 0L
        if (written != bytes.size.toLong()) {
            runCatching { context.contentResolver.delete(uri, null, null) }
            return@runCatching null
        }
        uri.toString()
    }.getOrNull()

    private fun deleteExisting(collection: Uri, displayName: String, relative: String) {
        runCatching {
            context.contentResolver.delete(
                collection,
                "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
                arrayOf(displayName, relative),
            )
        }
    }

    private fun fetchCover(url: String): ByteArray? = runCatching {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            .build()
        LocalNetwork.guard(request.url.host) { client.newCall(request).execute() }.use { response ->
            if (!response.isSuccessful) return null
            response.body?.bytes()?.takeIf { it.size > 1024 }
        }
    }.getOrNull()

    private fun workDir(): File = File(context.cacheDir, "downloads").apply { mkdirs() }

    suspend fun clearPending() = withContext(Dispatchers.IO) {
        runCatching {
            workDir().listFiles()?.forEach { file ->
                if (file.name.startsWith("pending-")) file.delete()
            }
        }
        Unit
    }

    suspend fun discard(songId: Long) = withContext(Dispatchers.IO) {
        runCatching {
            workDir().listFiles()?.forEach { file ->
                if (file.name.startsWith("pending-$songId.")) file.delete()
            }
        }
        Unit
    }

    /**
     * 这些歌里哪些已经下载过：下载记录里有、文件也还在的；
     * 记录清掉了但文件留着的，按下载目录里的文件名加时长认出来。
     */
    suspend fun alreadyDownloaded(songs: List<NeteaseSong>, records: List<DownloadRecord>): Set<Long> = withContext(Dispatchers.IO) {
        val byId = records.associateBy(DownloadRecord::songId)
        val found = HashSet<Long>()
        val rest = ArrayList<NeteaseSong>()
        songs.forEach { song ->
            val uri = byId[song.id]?.audioUri?.takeIf(String::isNotBlank)
            if (uri != null && fileExists(uri)) found += song.id else rest += song
        }
        if (rest.isNotEmpty()) {
            val files = downloadedFiles()
            rest.forEach { song ->
                val same = files[baseName(song)].orEmpty().any { duration -> sameLength(duration, song) }
                if (same) found += song.id
            }
            runCatching { findInTree(rest.filter { it.id !in found }) }.getOrNull()?.let(found::addAll)
        }
        found
    }

    /** 自选位置里读不到时长，只按文件名认：直接放着的音频，或同名子文件夹里有音频 */
    private fun findInTree(songs: List<NeteaseSong>): Set<Long> {
        if (songs.isEmpty()) return emptySet()
        val tree = location.open() ?: return emptySet()
        fun audioStems(names: Set<String>) = names.filter { it.substringAfterLast('.', "").lowercase() in AUDIO_EXTENSIONS }
            .flatMap { name -> name.substringBeforeLast('.').let { listOf(it, it.replace(COPY_SUFFIX, "")) } }.toSet()
        val entries = tree.list(tree.root)
        val stems = audioStems(entries.filterValues { !it.directory }.keys)
        return songs.filter { song ->
            val base = baseName(song)
            base in stems || entries[base]?.takeIf { it.directory }?.let { base in audioStems(tree.list(it.uri).keys) } == true
        }.mapTo(HashSet()) { it.id }
    }

    private data class Found(
        val uri: Uri, val name: String, val folder: String, val bytes: Long, val at: Long, val lyrics: String?, val cover: String?, val folderUri: String?,
    )

    /**
     * 文件还在、下载记录却没有的歌，按文件补一条记录。
     * 文件已经记在别的编号下面的（同一首从网易云和洛雪各点了一次）不再补，免得一个文件占两条。
     */
    suspend fun recoverRecords(songs: List<NeteaseSong>, records: List<DownloadRecord>): List<DownloadRecord> = withContext(Dispatchers.IO) {
        val known = records.filter { it.audioUri.isNotBlank() && fileExists(it.audioUri) }
        val ids = known.mapTo(HashSet()) { it.songId }
        val taken = known.mapTo(HashSet()) { it.folder to it.fileName }
        val missing = songs.filter { it.id !in ids }
        if (missing.isEmpty()) return@withContext emptyList()
        val shared = runCatching { sharedFiles() }.getOrDefault(emptyList())
        val tree = runCatching { location.open() }.getOrNull()
        val entries = tree?.let { runCatching { it.list(it.root) }.getOrNull() }.orEmpty()
        missing.mapNotNull { song ->
            val base = baseName(song)
            val found = shared.firstOrNull { (file, duration) ->
                stemMatches(file.name, base) && sameLength(duration, song) && (file.folder to file.name) !in taken
            }?.first ?: tree?.let { runCatching { fileInTree(it, entries, base) }.getOrNull() }?.takeIf { (it.folder to it.name) !in taken }
                ?: return@mapNotNull null
            taken += found.folder to found.name
            recordOf(song, found)
        }
    }

    private fun recordOf(song: NeteaseSong, file: Found): DownloadRecord {
        var tagged = false
        var cover = false
        runCatching {
            android.media.MediaMetadataRetriever().use { reader ->
                reader.setDataSource(context, file.uri)
                tagged = !reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE).isNullOrBlank()
                cover = reader.embeddedPicture != null
            }
        }
        val kbps = if (song.durationMs > 0L) file.bytes * 8 / song.durationMs else 320L
        return DownloadRecord(
            songId = song.id,
            title = song.title,
            artist = song.artist,
            album = song.album,
            fileName = file.name,
            folder = file.folder,
            bytes = file.bytes,
            level = when {
                file.name.substringAfterLast('.').lowercase() in setOf("flac", "wav") -> "lossless"
                kbps >= 250L -> "exhigh"
                kbps >= 160L -> "higher"
                else -> "standard"
            },
            audioUri = file.uri.toString(),
            lyricsUri = file.lyrics,
            coverUri = file.cover,
            at = file.at.takeIf { it > 0L } ?: System.currentTimeMillis(),
            tagged = tagged,
            coverEmbedded = cover,
            folderUri = file.folderUri,
        )
    }

    /** 默认位置里的音频和时长，连同旁边同名的歌词、封面 */
    private fun sharedFiles(): List<Pair<Found, Long>> {
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val audio = ArrayList<Pair<Found, Long>>()
        val extras = HashMap<String, String>()
        context.contentResolver.query(
            collection,
            arrayOf(
                MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH,
                MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.DURATION,
            ),
            "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
            arrayOf("$FOLDER/%"),
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1) ?: continue
                val path = cursor.getString(2)?.trimEnd('/') ?: continue
                val uri = android.content.ContentUris.withAppendedId(collection, cursor.getLong(0))
                if (name.substringAfterLast('.', "").lowercase() in AUDIO_EXTENSIONS) {
                    audio += Found(uri, name, path, cursor.getLong(3), cursor.getLong(4) * 1000L, null, null, null) to cursor.getLong(5)
                } else {
                    extras["$path/$name"] = uri.toString()
                }
            }
        }
        return audio.map { (file, duration) ->
            val stem = "${file.folder}/${file.name.substringBeforeLast('.')}"
            file.copy(lyrics = extras["$stem.lrc"], cover = extras["$stem.jpg"]) to duration
        }
    }

    private fun fileInTree(tree: DownloadTree, entries: Map<String, DownloadTree.Entry>, base: String): Found? {
        val own = entries[base]?.takeIf { it.directory }
        return listOfNotNull(own?.let { tree.list(it.uri) to it.uri }, entries to null).firstNotNullOfOrNull { (files, directory) ->
            val (name, entry) = files.entries.firstOrNull { !it.value.directory && isAudio(it.key) && stemMatches(it.key, base) } ?: return@firstNotNullOfOrNull null
            val stem = name.substringBeforeLast('.')
            Found(
                uri = entry.uri,
                name = name,
                folder = tree.label + if (directory != null) "/$base" else "",
                bytes = tree.number(entry.uri, DocumentsContract.Document.COLUMN_SIZE),
                at = tree.number(entry.uri, DocumentsContract.Document.COLUMN_LAST_MODIFIED),
                lyrics = files["$stem.lrc"]?.uri?.toString(),
                cover = files["$stem.jpg"]?.uri?.toString(),
                folderUri = directory?.toString(),
            )
        }
    }

    private fun isAudio(name: String) = name.substringAfterLast('.', "").lowercase() in AUDIO_EXTENSIONS

    private fun stemMatches(name: String, base: String): Boolean =
        name.substringBeforeLast('.').let { it == base || it.replace(COPY_SUFFIX, "") == base }

    private fun sameLength(duration: Long, song: NeteaseSong): Boolean =
        duration <= 0L || song.durationMs <= 0L || kotlin.math.abs(duration - song.durationMs) <= 3_000L

    /** 删掉一条下载记录对应的文件。返回 false 表示文件删了，但空文件夹因为没有权限留着 */
    suspend fun deleteFiles(record: DownloadRecord): Boolean = withContext(Dispatchers.IO) {
        listOfNotNull(record.audioUri.takeIf(String::isNotBlank), record.lyricsUri, record.coverUri).forEach { text ->
            runCatching {
                val uri = Uri.parse(text)
                if (DocumentsContract.isTreeUri(uri)) DocumentsContract.deleteDocument(context.contentResolver, uri)
                else context.contentResolver.delete(uri, null, null)
            }
        }
        if (record.folderUri != null) {
            runCatching { Uri.parse(record.folderUri).let { DownloadTree(context, it, "").deleteIfEmpty(it) } }
            return@withContext true
        }
        // 没开「同时保存歌词/封面」时歌直接放在公共的下载目录里，那个目录绝不能整个删掉
        if (!isSongFolder(record.folder)) true else purgeFolder(record.folder.trimEnd('/') + "/")
    }

    private fun purgeFolder(path: String): Boolean {
        listOf(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), MediaStore.Downloads.EXTERNAL_CONTENT_URI).forEach { collection ->
            runCatching {
                context.contentResolver.delete(collection, "${MediaStore.MediaColumns.RELATIVE_PATH} = ?", arrayOf(path))
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R && !android.os.Environment.isExternalStorageManager()) return false
        val root = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
        val target = File(root, path.removePrefix("Download/").trim('/'))
        return !target.exists() || runCatching { target.deleteRecursively() }.getOrDefault(false)
    }

    private fun fileExists(uri: String): Boolean = runCatching {
        context.contentResolver.openFileDescriptor(Uri.parse(uri), "r")?.use { true } ?: false
    }.getOrDefault(false)

    /** 下载目录里的音频：去掉扩展名和「 (2)」后缀的文件名 → 时长 */
    private fun downloadedFiles(): Map<String, List<Long>> = runCatching {
        val files = HashMap<String, MutableList<Long>>()
        context.contentResolver.query(
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DURATION),
            "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
            arrayOf("$FOLDER/%"),
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(0) ?: continue
                if (name.substringAfterLast('.', "").lowercase() !in AUDIO_EXTENSIONS) continue
                val duration = if (cursor.isNull(1)) 0L else cursor.getLong(1)
                val stem = name.substringBeforeLast('.')
                setOf(stem, stem.replace(COPY_SUFFIX, "")).forEach { files.getOrPut(it) { ArrayList() } += duration }
            }
        }
        files
    }.getOrDefault(emptyMap())

    private fun uniqueName(base: String, extension: String, relative: String): String {
        val existing = existingNames(relative)
        var candidate = "$base.$extension"
        var index = 2
        while (candidate in existing && index < 100) {
            candidate = "$base ($index).$extension"
            index++
        }
        return candidate
    }

    private fun existingNames(relative: String): Set<String> = runCatching {
        val names = HashSet<String>()
        context.contentResolver.query(
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
            arrayOf(relative),
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                cursor.getString(0)?.let(names::add)
            }
        }
        names
    }.getOrDefault(emptySet())

    private fun baseName(song: NeteaseSong): String {
        val title = song.title.ifBlank { "未知歌曲" }
        val raw = "${song.artist.replace("/", "、").ifBlank { "未知艺术家" }} - $title"
        val cleaned = raw.map { character ->
            if (character in ILLEGAL || character.code < 0x20) '_' else character
        }.joinToString("").trim().trimEnd('.')
        return cleaned.take(96).ifBlank { "netease_${song.id}" }
    }

    private fun extensionFor(info: NeteaseDownloadInfo): String {
        val type = info.type.lowercase()
        return when {
            type.contains("flac") -> "flac"
            type.contains("mp3") -> "mp3"
            type.contains("m4a") || type.contains("aac") || type.contains("mp4") -> "m4a"
            type.contains("wav") -> "wav"
            else -> {
                val path = info.url.substringBefore('?').lowercase()
                when {
                    path.endsWith(".flac") -> "flac"
                    path.endsWith(".mp3") -> "mp3"
                    path.endsWith(".m4a") || path.endsWith(".mp4") -> "m4a"
                    path.endsWith(".wav") -> "wav"
                    info.level == "lossless" || info.level == "hires" || info.level == "jymaster" -> "flac"
                    else -> "mp3"
                }
            }
        }
    }

    private fun mimeFor(extension: String): String = when (extension) {
        "flac" -> "audio/flac"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "wav" -> "audio/wav"
        else -> "audio/*"
    }

    private fun lyricsText(lyrics: StoredLyrics): String {
        val base = lyrics.lyrics.ifBlank { lyrics.wordLyrics }
        val translation = lyrics.translationLyrics
        if (base.isBlank()) return ""
        if (translation.isBlank()) return base
        val translated = HashMap<String, String>()
        translation.lineSequence().forEach { line ->
            val stamp = stampOf(line)
            if (stamp.isNotEmpty()) {
                val text = line.removePrefix(stamp).trim()
                if (text.isNotEmpty()) translated[stamp] = text
            }
        }
        if (translated.isEmpty()) return base
        return buildString {
            base.lineSequence().forEach { line ->
                append(line)
                append('\n')
                translated[stampOf(line)]?.let { text ->
                    append(stampOf(line))
                    append(text)
                    append('\n')
                }
            }
        }
    }

    private fun stampOf(line: String): String {
        if (!line.startsWith("[")) return ""
        val end = line.indexOf(']')
        return if (end > 0) line.substring(0, end + 1) else ""
    }

    companion object {
        const val FOLDER = "Download/Olbyine"

        /** 是不是默认位置里某一首歌自己的子文件夹 */
        internal fun isSongFolder(folder: String): Boolean =
            folder.startsWith("$FOLDER/") && folder.removePrefix("$FOLDER/").trim('/').let { it.isNotBlank() && it != "." && it != ".." }

        // text/plain 会让 MediaStore 把 .lrc 补成 .lrc.txt，octet-stream 不做扩展名推断
        const val MIME_LRC = "application/octet-stream"
        private val AUDIO_EXTENSIONS = setOf("flac", "mp3", "m4a", "wav", "ogg", "aac")
        private val COPY_SUFFIX = Regex(" \\(\\d+\\)$")
        private val ILLEGAL = setOf('\\', '/', ':', '*', '?', '"', '<', '>', '|', '\u0000')
    }
}
