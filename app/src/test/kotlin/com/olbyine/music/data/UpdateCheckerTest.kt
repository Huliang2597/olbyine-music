package com.olbyine.music.data

import android.app.Application
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class UpdateCheckerTest {
    private fun checker(api: () -> Pair<Int, String>, page: () -> Pair<Int, String?>) = UpdateChecker(
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val builder = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("")
            if (request.url.host == "api.github.com") {
                val (code, body) = api()
                builder.code(code).body(body.toResponseBody("application/json".toMediaType())).build()
            } else {
                val (code, location) = page()
                builder.code(code).apply { location?.let { header("Location", it) } }.body("".toResponseBody(null)).build()
            }
        }.build(),
    )

    private val release = """{"tag_name":"v1.5.1","body":"说明","html_url":"https://github.com/x/releases/tag/v1.5.1",
        "assets":[{"name":"a.txt","browser_download_url":"t"},{"name":"Olbyine.apk","browser_download_url":"https://a/b.apk"}]}"""
    private val offline: () -> Nothing = { throw IOException("timeout") }

    private fun failure(checker: UpdateChecker) = runCatching { runBlocking { checker.check("1.5.0") } }.exceptionOrNull()?.message.orEmpty()

    @Test
    fun `有新版本和已是最新`() = runBlocking {
        val checker = checker({ 200 to release }, offline)
        assertEquals("https://a/b.apk", checker.check("1.5.0")?.apkUrl)
        assertNull(checker.check("1.5.1"))
    }

    @Test
    fun `接口被限次数时改从网页地址取版本`() = runBlocking {
        val checker = checker({ 403 to "{}" }, { 302 to "https://github.com/x/releases/tag/v1.5.1" })
        val update = checker.check("1.5.0")
        assertEquals("1.5.1", update?.version)
        assertEquals("https://github.com/x/releases/tag/v1.5.1", update?.pageUrl)
        assertNull(checker.check("1.5.1"))
    }

    @Test
    fun `查不到时要报错，不能说已是最新`() {
        assertTrue("限制" in failure(checker({ 403 to "{}" }, offline)))
        assertTrue("连不上" in failure(checker(offline, offline)))
        assertTrue(failure(checker({ 200 to "<html>" }, { 200 to null })).isNotEmpty())
    }
}
