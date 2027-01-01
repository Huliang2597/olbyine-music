package com.olbyine.music.data

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.TreeSet
import java.util.concurrent.atomic.AtomicLong

/**
 * 缓存总上限：封面、歌单列表、动态封面等加在一起不超过设定的大小，超出时从最久没用过的删起。
 * 只管能重新下载的东西；下载的歌、正在下载的临时文件、用户编辑过的资料都不在这里。
 */
object CacheLimit {
    const val UNLIMITED = 0
    const val DEFAULT_MB = 1024
    val OPTIONS = listOf(
        200 to "200 MB", 500 to "500 MB", 1024 to "1 GB", 2048 to "2 GB",
        5120 to "5 GB", 10240 to "10 GB", UNLIMITED to "无限制",
    )

    /** 一类缓存：叫什么、做什么时会增加、存在缓存目录的哪些文件夹里 */
    class Kind(val title: String, val reason: String, val folders: List<String>)

    /** 某一类现在占了多少；[limited] 为 false 的不受上限约束 */
    class Share(val title: String, val reason: String, val bytes: Long, val limited: Boolean = true)

    private val KINDS = listOf(
        Kind("在线封面与图片", "浏览网易云、洛雪、SoundCloud 等在线歌曲和歌单时的封面，以及头像、评论和动态里的图片", listOf("remote-art", "tv-art")),
        Kind("网盘歌曲封面", "WebDAV 歌曲的内嵌封面，看到哪首就存哪首", listOf("dav-covers")),
        Kind("播放页与锁屏封面", "播放本地歌曲、使用锁屏样式或监听其他播放器时取出的封面", listOf("player-cover", "lock-cover", "external-covers")),
        Kind("歌手标志", "打开歌手页时下载的歌手标志图片", listOf("artist-brand")),
        Kind("歌单列表", "打开过的网易云歌单的歌曲列表，下次打开能马上显示", listOf("ncm-lists")),
    )

    /** 缓存目录里归这里管的文件夹 */
    private val FOLDERS = KINDS.flatMap { it.folders }
    private const val MB = 1024L * 1024
    /** 刚写入或刚用过的不删：界面可能正拿着它的路径 */
    private const val FRESH_MS = 60_000L
    /** 一小时内用过的不重复记时间，省得每次显示都写一次磁盘 */
    private const val TOUCH_MS = 3_600_000L

    private const val STARTUP_DELAY_MS = 8_000L

    private var root: File? = null
    private var scope: CoroutineScope? = null
    private var motionSpace: () -> Long = { 0L }
    private val written = AtomicLong()
    private val trimLock = Any()
    @Volatile private var limitMb = DEFAULT_MB

    @get:OptIn(UnstableApi::class)
    internal val motionEvictor = MotionEvictor(motionBytes(DEFAULT_MB))

    @OptIn(UnstableApi::class)
    fun attach(cacheDir: File, limitMb: Int, scope: CoroutineScope, motionSpace: () -> Long) {
        root = cacheDir
        this.scope = scope
        this.motionSpace = motionSpace
        this.limitMb = limitMb
        motionEvictor.setLimit(motionBytes(limitMb))
        scope.launch(Dispatchers.IO) {
            // 启动时先让界面出来，再检查
            delay(STARTUP_DELAY_MS)
            trim()
        }
    }

    /** 改了立刻生效；返回的任务结束时已经清理完 */
    @OptIn(UnstableApi::class)
    fun setLimit(value: Int): Job? {
        limitMb = value
        return scope?.launch(Dispatchers.IO) {
            motionEvictor.setLimit(motionBytes(value))
            trim()
        }
    }

    fun folders(cacheDir: File): List<File> = FOLDERS.map { File(cacheDir, it) }

    /** 每一类各占多少，按从大到小排；[metadataBytes] 是不受上限约束的歌手与专辑资料 */
    fun shares(cacheDir: File, metadataBytes: Long): List<Share> {
        fun size(folder: File) = folder.walkTopDown().filter(File::isFile).sumOf(File::length)
        return (
            KINDS.map { kind -> Share(kind.title, kind.reason, kind.folders.sumOf { size(File(cacheDir, it)) }) } +
                Share("动态封面视频", "播放带 Apple Music 动态封面的专辑时下载的短视频，单个几 MB 到几十 MB", runCatching(motionSpace).getOrDefault(0L)) +
                Share("歌手与专辑资料", "自动补全或手动获取的歌手照片、简介和专辑介绍；不受上限约束，只会在清理缓存时删除", metadataBytes, limited = false)
            ).sortedByDescending { it.bytes }
    }

    /** 用到了缓存里的文件：记下时间，清理时排到后面 */
    fun used(file: File) {
        val now = System.currentTimeMillis()
        if (now - file.lastModified() > TOUCH_MS) file.setLastModified(now)
    }

    /** 往缓存里写了 [bytes] 字节：攒够一定量（最多 16 MB）就检查一次是否超出 */
    fun wrote(bytes: Long) {
        val limit = limitMb
        if (limit == UNLIMITED) return
        if (written.addAndGet(bytes) < minOf(limit * MB / 40, 16 * MB)) return
        written.set(0L)
        scope?.launch(Dispatchers.IO) { trim() }
    }

    private fun trim() {
        val cacheDir = root ?: return
        val limit = limitMb
        if (limit == UNLIMITED) return
        synchronized(trimLock) {
            runCatching { trimFiles(folders(cacheDir), limit * MB - runCatching(motionSpace).getOrDefault(0L)) }
        }
    }

    /** 超出 [limit] 时删到九成，免得每存一张图就要清理一次；返回删掉的字节数 */
    internal fun trimFiles(folders: List<File>, limit: Long, now: Long = System.currentTimeMillis()): Long {
        class Entry(val file: File, val size: Long, val usedAt: Long)
        val entries = folders.flatMap { folder ->
            folder.walkTopDown().filter(File::isFile).map { Entry(it, it.length(), it.lastModified()) }.toList()
        }
        val total = entries.sumOf { it.size }
        if (total <= limit) return 0L
        val target = limit.coerceAtLeast(0L) / 10 * 9
        var freed = 0L
        for (entry in entries.sortedBy { it.usedAt }) {
            if (total - freed <= target) break
            if (entry.size == 0L || now - entry.usedAt < FRESH_MS) continue
            if (entry.file.delete()) freed += entry.size
        }
        return freed
    }

    /** 动态封面最多占总上限的四分之一，其余留给封面图片 */
    internal fun motionBytes(limitMb: Int): Long = if (limitMb == UNLIMITED) Long.MAX_VALUE else limitMb * MB / 4
}

/** 动态封面视频的缓存清理：和 Media3 自带的一样按最近使用清理，但上限可以随时改 */
@OptIn(UnstableApi::class)
internal class MotionEvictor(@Volatile private var maxBytes: Long) : CacheEvictor {
    private val spans = TreeSet<CacheSpan> { a, b ->
        if (a.lastTouchTimestamp == b.lastTouchTimestamp) a.compareTo(b) else a.lastTouchTimestamp.compareTo(b.lastTouchTimestamp)
    }
    private var size = 0L
    private var cache: Cache? = null

    fun setLimit(value: Long) {
        val target = synchronized(this) { maxBytes = value; cache } ?: return
        // 缓存自己的方法都锁在它自身上，这里用同一把锁，避免和正在播放的读写撞上
        synchronized(target) { evict(target, 0L) }
    }

    override fun requiresCacheSpanTouches() = true

    override fun onCacheInitialized() = Unit

    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length != -1L) evict(cache, length)
    }

    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        add(cache, span)
        CacheLimit.wrote(span.length)
    }

    private fun add(cache: Cache, span: CacheSpan) {
        synchronized(this) { this.cache = cache }
        spans.add(span)
        size += span.length
        evict(cache, 0L)
    }

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        if (spans.remove(span)) size -= span.length
    }

    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        onSpanRemoved(cache, oldSpan)
        add(cache, newSpan)
    }

    private fun evict(cache: Cache, incoming: Long) {
        while (size > maxBytes - incoming && spans.isNotEmpty()) cache.removeSpan(spans.first())
    }
}
