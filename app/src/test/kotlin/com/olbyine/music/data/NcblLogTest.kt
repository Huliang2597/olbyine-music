package com.olbyine.music.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class NcblLogTest {
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    @Test
    fun chacha20MatchesRfc8439() {
        val key = ByteArray(32) { it.toByte() }
        val nonce = byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0x4a, 0, 0, 0, 0)
        val text = "Ladies and Gentlemen of the class of '99: If I could offer you only one tip for the future, sunscreen would be it."
        val out = NcblLog.chacha20(key, 1, nonce, text.toByteArray())
        assertEquals("6e2e359a2568f98041ba0728dd0d6981e97e7aec1d4360c20a27afccfd9fae0bf91b65c5524733ab8f593dabcd62b3571639d624e65152ab8f530c359f0861d807ca0dbf500d6a6156a38e088a22b65e52bc514d16ccf806818ce91ab77937365af90bbf74a35be6b40b8eedf2785e42874d", hex(out))
    }

    @Test
    fun rsaWrapMatchesReference() {
        assertEquals("6bbe1d33edab42781e9413abedb5d845a16ac5cbd798efc8f4bf5c57d8a11719", hex(NcblLog.rsaWrap(ByteArray(32) { (it + 1).toByte() })))
    }

    @Test
    fun writesZstdSample() {
        val dir = System.getenv("NCBL_OUT") ?: return
        val body = NcblLog.records(Triple(1L, "_plv", org.json.JSONObject().put("id", "1").put("name", "测试")))
        File(dir, "small.txt").writeText(body)
        File(dir, "small.zst").writeBytes(NcblLog.zstdRaw(body.toByteArray()))
        val big = (0 until 300_000).joinToString("") { (it % 10).toString() }
        File(dir, "big.txt").writeText(big)
        File(dir, "big.zst").writeBytes(NcblLog.zstdRaw(big.toByteArray()))
        File(dir, "empty.zst").writeBytes(NcblLog.zstdRaw(ByteArray(0)))
        File(dir, "full.bin").writeBytes(NcblLog.encrypt("{\"a\":1}", body))
    }
}
