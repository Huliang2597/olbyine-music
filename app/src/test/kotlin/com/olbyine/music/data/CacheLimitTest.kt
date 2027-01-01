package com.olbyine.music.data

import android.content.Context
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.SimpleCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class CacheLimitTest {
    @get:Rule val temp = TemporaryFolder()
    private val now = 1_800_000_000_000L

    private fun file(folder: File, name: String, size: Int, ageMinutes: Long) = File(folder, name).apply {
        parentFile!!.mkdirs()
        writeBytes(ByteArray(size))
        setLastModified(now - ageMinutes * 60_000L)
    }

    @Test fun `超出时从最久没用的删起并留出余量`() {
        val a = temp.newFolder("a")
        val b = temp.newFolder("b")
        val oldest = file(a, "1", 400, 100)
        val older = file(b, "2", 400, 90)
        val recent = file(a, "3", 400, 10)
        assertEquals(400L, CacheLimit.trimFiles(listOf(a, b), 1_000L, now))
        assertFalse(oldest.exists())
        assertTrue(older.exists() && recent.exists())
    }

    @Test fun `没超出时一个都不删`() {
        val a = temp.newFolder("a")
        file(a, "1", 400, 100)
        assertEquals(0L, CacheLimit.trimFiles(listOf(a, File(a, "missing")), 400L, now))
        assertEquals(1, a.list()!!.size)
    }

    @Test fun `刚写入的不删`() {
        val a = temp.newFolder("a")
        val fresh = file(a, "1", 400, 0)
        val old = file(a, "2", 400, 5)
        CacheLimit.trimFiles(listOf(a), 0L, now)
        assertTrue(fresh.exists())
        assertFalse(old.exists())
    }


    @Test fun `用过的会更新时间`() {
        val old = File(temp.root, "1").apply { writeBytes(ByteArray(1)); setLastModified(System.currentTimeMillis() - 86_400_000L) }
        CacheLimit.used(old)
        assertTrue(System.currentTimeMillis() - old.lastModified() < 60_000L)
    }

    @Test fun `动态封面缓存可以随时调小`() {
        val context = org.robolectric.RuntimeEnvironment.getApplication() as Context
        val evictor = MotionEvictor(Long.MAX_VALUE)
        val cache = SimpleCache(temp.newFolder("motion"), evictor, StandaloneDatabaseProvider(context))
        try {
            repeat(5) { index ->
                val key = "k$index"
                val hole = cache.startReadWrite(key, 0L, 100L)
                val part = cache.startFile(key, 0L, 100L).apply { writeBytes(ByteArray(100)) }
                cache.commitFile(part, 100L)
                cache.releaseHoleSpan(hole)
                Thread.sleep(5)
            }
            assertEquals(500L, cache.cacheSpace)
            evictor.setLimit(250L)
            assertEquals(200L, cache.cacheSpace)
            assertEquals(setOf("k3", "k4"), cache.keys)
            evictor.setLimit(Long.MAX_VALUE)
            assertEquals(200L, cache.cacheSpace)
        } finally {
            cache.release()
        }
    }

    @Test fun `清理缓存时保留自己编辑过的歌手资料`() {
        val context = org.robolectric.RuntimeEnvironment.getApplication() as Context
        val repository = OnlineMetadataRepository(context, AppleMusicClient(context))
        val mine = repository.saveImage("artist", "甲", ByteArray(10))
        repository.saveArtist(ArtistInfo("甲", mine, "我写的", null, true))
        val fetched = repository.saveImage("artist", "乙", ByteArray(10))
        repository.saveArtist(ArtistInfo("乙", fetched, "网上的", null, false))
        assertTrue(repository.clearCache() > 0L)
        assertEquals(0L, repository.cacheBytes())
        assertEquals(mine, repository.artist("甲")?.imagePath)
        assertEquals(null, repository.artist("乙"))
        assertFalse(File(fetched).exists())
    }
}
