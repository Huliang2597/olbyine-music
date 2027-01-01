package com.olbyine.music.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 网盘歌曲自带的封面：看到哪首才取哪首，只下载封面那一段，取过的存在缓存里。
 * 没有封面的也记下来，不会反复去问；网络出错的不记，下次再试。
 */
internal object RemoteCovers {
    private lateinit var directory: File
    private lateinit var webDav: WebDavRepository
    private lateinit var context: android.content.Context
    private val locks = ConcurrentHashMap<String, Any>()
    private val gate = Semaphore(4)

    fun attach(context: android.content.Context, webDav: WebDavRepository) {
        this.context = context.applicationContext
        directory = File(context.cacheDir, "dav-covers").apply { mkdirs() }
        this.webDav = webDav
    }

    fun handles(source: String): Boolean = source.startsWith("http", true) && ::webDav.isInitialized && webDav.owns(source)

    private fun fileOf(source: String) = File(directory, MusicLibraryRepository.sha256(source))

    private fun missing(source: String) = File(directory, MusicLibraryRepository.sha256(source) + ".none")

    /** 重新扫描时，之前认定没有封面的也重新找一遍 */
    fun forgetMissing() {
        if (::directory.isInitialized) directory.listFiles { file -> file.name.endsWith(".none") }?.forEach(File::delete)
    }

    /** 已经取过的封面文件 */
    fun cached(source: String): File? = fileOf(source).takeIf { it.length() > 0L }?.also(CacheLimit::used)

    /** 界面用：排队去取，滑出屏幕的会自动退出排队 */
    suspend fun load(source: String): File? = cached(source) ?: withContext(Dispatchers.IO) {
        gate.withPermit { runCatching { fetch(source) }.getOrNull() }
    }

    fun bytes(source: String): ByteArray? = runCatching { fetch(source)?.readBytes() }.getOrNull()

    /** 没有封面时返回 null；网络出错时抛出异常 */
    fun fetch(source: String): File? {
        cached(source)?.let { return it }
        if (missing(source).exists()) return null
        return synchronized(locks.getOrPut(source) { Any() }) {
            cached(source)?.let { return@synchronized it }
            if (missing(source).exists()) return@synchronized null
            val headers = webDav.headersFor(source)
            val raw = try {
                RemoteAudio(source, headers, withPictures = true).picture(context, android.net.Uri.parse(source).lastPathSegment.orEmpty())
            } catch (_: RemoteAudio.NoRangeException) {
                val retriever = android.media.MediaMetadataRetriever()
                try {
                    retriever.setDataSource(source, headers)
                    retriever.embeddedPicture
                } finally {
                    runCatching { retriever.release() }
                }
            }
            directory.mkdirs()
            val picture = raw?.let(MusicLibraryRepository::shrinkCover)
            if (picture == null) {
                missing(source).createNewFile()
                return@synchronized null
            }
            val file = fileOf(source)
            val part = File(directory, file.name + ".part")
            part.writeBytes(picture)
            if (part.renameTo(file)) file.also { CacheLimit.wrote(picture.size.toLong()) } else null
        }
    }
}
