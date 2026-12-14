package com.olbyine.music.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.SecureRandom

/**
 * 网易云桌面客户端的 NCBL 加密日志（听歌记录 PLV / PLD 上报用）。
 *
 * 格式与流程移植自 NeteaseCloudMusicApi Enhanced 的 util/ncbl.js 与 module/scrobble_v1.js
 * （MIT，原始实现来自 folltoshe/netease-report-listen-song）：
 * - 正文：一组 “时间\x01动作\x01JSON” 记录，zstd 压缩后按 32 KB 切帧，每帧 ChaCha20(KEY_A) 加密；
 * - 头部：NCBL 魔数、版本 3、UUID（前 12 字节作 nonce）、KEY_B = RSA(KEY_A)（256 位模数）；
 * - meta（cookie JSON）用 KEY_B 做 ChaCha20 加密放在头部之后。
 *
 * zstd 这里写的是“原样块”（Raw_Block）帧：完全符合 zstd 规范，任何解码器都能解，
 * 日志只有一两 KB，不压缩也无所谓，省掉一整个原生压缩库。
 */
internal object NcblLog {
    private val random = SecureRandom()

    private val RSA_N = BigInteger("fd90bd466ff9bc8a3fec2fbcf263b90d5c564879fa5d7aab89b31c1d5cb4139d", 16)
    private val RSA_E = BigInteger.valueOf(65537)
    private const val VERSION = 3
    private const val HEADER_FIXED = 70
    private const val META_BLOCK = 0x4343
    private const val MAX_FRAME = 0x8000

    fun records(vararg rows: Triple<Long, String, JSONObject>): String =
        rows.joinToString("") { (time, action, data) -> "$time\u0001$action\u0001$data" }

    fun encrypt(meta: String, body: String): ByteArray {
        val metaBytes = meta.toByteArray(Charsets.UTF_8)
        val bodyBytes = body.toByteArray(Charsets.UTF_8)

        val keyA = ByteArray(32).also(random::nextBytes)
        if ((keyA[0].toInt() and 0xFF) >= 0xA3) keyA[0] = 0xA2.toByte()
        val keyB = rsaWrap(keyA)

        val uuid = ByteArray(16).also(random::nextBytes)
        uuid[6] = ((uuid[6].toInt() and 0x0F) or 0x40).toByte()
        uuid[8] = ((uuid[8].toInt() and 0x3F) or 0x80).toByte()
        val nonce = uuid.copyOfRange(0, 12)
        val counter = (le32(uuid, 12) ushr 2).toInt()
        val baseSeq = random.nextInt(0x10000)

        val metaCipher = chacha20(keyB, counter, nonce, metaBytes)
        val metaBlock = ByteArray(4 + metaCipher.size)
        put16(metaBlock, 0, META_BLOCK)
        put16(metaBlock, 2, metaCipher.size)
        metaCipher.copyInto(metaBlock, 4)
        val headerLength = HEADER_FIXED + metaBlock.size

        val compressed = zstdRaw(bodyBytes)
        val frames = ByteArrayOutputStream()
        var seq = baseSeq
        var offset = 0
        do {
            val end = minOf(offset + MAX_FRAME, compressed.size)
            val cipher = chacha20(keyA, counter, nonce, compressed.copyOfRange(offset, end))
            val head = ByteArray(6)
            put16(head, 0, cipher.size)
            put32(head, 2, seq.toLong())
            frames.write(head)
            frames.write(cipher)
            seq++
            offset += MAX_FRAME
        } while (offset < compressed.size)
        val trailing = frames.toByteArray()

        val header = ByteArray(HEADER_FIXED)
        "NCBL".toByteArray(Charsets.US_ASCII).copyInto(header, 0)
        put32(header, 4, VERSION.toLong())
        put16(header, 8, headerLength)
        uuid.copyInto(header, 10)
        keyB.copyInto(header, 26)
        put32(header, 58, baseSeq.toLong())
        put32(header, 62, (seq - 1).toLong())
        put32(header, 66, trailing.size.toLong())
        return header + metaBlock + trailing
    }

    /** 桌面客户端“开始播放”（进最近播放）。 */
    fun plv(song: Song, ctx: Context): JSONObject {
        val now = System.currentTimeMillis()
        val refer = "[F:63][$now#933#${ctx.version}#${ctx.versionCode}#c9156c3][e][2][23][cell_pc_songlist_song:2|page_pc_songlist_songflow|page_mine_like_music][${song.id}:song:x:x|:::|${song.sourceId}:list::]"
        return common(song, ctx)
            .put("bitrate", song.bitrate)
            .put("resource_time", song.totalSeconds)
            .put("musiceffect_id", "")
            .put("app_mode", 2)
            .put("bitrate_level", song.level)
            .put("_addrefer", refer)
            .put(
                "_multirefers",
                JSONArray(listOf(
                    "[F:26][s][18][_ai]", "[F:26][s][12][_ai]",
                    "[F:63][$now#933#${ctx.version}#${ctx.versionCode}#c9156c3][e][2][8][cell_pc_main_tab_entrance:6|page_pc_main_tab][我喜欢的音乐:spm::|:::]",
                    "[F:26][s][5][_ai]", "[F:26][s][0][_ai]",
                )),
            )
            .put("fee", 1)
    }

    /** 桌面客户端“播放结束”（计入听歌排行、累计听歌数）。 */
    fun pld(song: Song, ctx: Context, played: Int): JSONObject {
        val now = System.currentTimeMillis()
        val refer = "[F:63][$now#616#${ctx.version}#${ctx.versionCode}#c9156c3][e][2][92][btn_pc_cover_play|cell_pc_songlist_song:6|page_pc_songlist_songflow|page_mine_like_music][:::|${song.id}:song:x:x|:::|${song.sourceId}:list::]"
        return common(song, ctx)
            .put("time", played)
            .put("realtime", played)
            .put("resource_time", song.totalSeconds)
            .put("musiceffect_id", "1001")
            .put("app_mode", 1)
            .put("lyriceffect", "default")
            .put("displayMode", "classic")
            .put("bitrate", song.bitrate)
            .put("bitrate_level", song.level)
            .put("_addrefer", refer)
            .put("_multirefers", JSONArray(listOf("[F:26][s][87][_ai]", "[F:26][s][81][_ai]", "[F:26][s][75][_ai]", "[F:26][s][69][_ai]", "[F:26][s][63][_ai]")))
            .put("fee", 8)
            .put("end", "interrupt")
    }

    private fun common(song: Song, ctx: Context) = JSONObject()
        .put("mode", "circulation")
        .put("download", 0)
        .put("alg", "")
        .put("status", "front")
        .put("id", song.id.toString())
        .put("type", "song")
        .put("is_listentogether", 0)
        .put("source", song.source)
        .put("is_heart", 0)
        .put("resource_ratio", "")
        .put("vipType", ctx.vipType)
        .put("file", 4)
        .put("rightSource", 0)
        .put("sourceId", song.sourceId)
        .put("sourcetype", "track")
        .put("libra_abt", "")
        .put("channel", ctx.channel)
        .put("curStartChannel", "")

    data class Song(val id: Long, val sourceId: String, val source: String, val totalSeconds: Int, val bitrate: Int = 320, val level: String = "exhigh")

    data class Context(
        val version: String,
        val versionCode: String,
        val channel: String,
        val vipType: String,
    )

    internal fun rsaWrap(keyA: ByteArray): ByteArray {
        val value = BigInteger(1, keyA).modPow(RSA_E, RSA_N).toByteArray()
        // BigInteger 可能多一个符号位 0 或者不足 32 字节：右对齐成 32 字节大端
        val out = ByteArray(32)
        val src = if (value.size > 32) value.copyOfRange(value.size - 32, value.size) else value
        src.copyInto(out, 32 - src.size)
        return out
    }

    /** 只有 Raw_Block 的 zstd 帧（单段、带 4 字节内容长度、不带校验）。 */
    internal fun zstdRaw(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(data.size + 32)
        out.write(byteArrayOf(0x28, 0xB5.toByte(), 0x2F, 0xFD.toByte()))
        out.write(0xA0) // Frame_Content_Size_flag=2（4 字节），Single_Segment=1
        out.write(ByteArray(4).also { put32(it, 0, data.size.toLong()) })
        val block = 128 * 1024
        var offset = 0
        do {
            val size = minOf(block, data.size - offset)
            val last = if (offset + size >= data.size) 1 else 0
            val header = last or (0 shl 1) or (size shl 3)
            out.write(header and 0xFF)
            out.write((header ushr 8) and 0xFF)
            out.write((header ushr 16) and 0xFF)
            out.write(data, offset, size)
            offset += size
        } while (offset < data.size)
        return out.toByteArray()
    }

    internal fun chacha20(key: ByteArray, counter: Int, nonce: ByteArray, data: ByteArray): ByteArray {
        val out = ByteArray(data.size)
        val state = IntArray(16)
        val work = IntArray(16)
        val stream = ByteArray(64)
        var offset = 0
        var block = counter
        while (offset < data.size) {
            state[0] = 0x61707865; state[1] = 0x3320646e; state[2] = 0x79622d32; state[3] = 0x6b206574
            for (i in 0 until 8) state[4 + i] = le32(key, i * 4).toInt()
            state[12] = block
            state[13] = le32(nonce, 0).toInt(); state[14] = le32(nonce, 4).toInt(); state[15] = le32(nonce, 8).toInt()
            state.copyInto(work)
            repeat(10) {
                quarter(work, 0, 4, 8, 12); quarter(work, 1, 5, 9, 13); quarter(work, 2, 6, 10, 14); quarter(work, 3, 7, 11, 15)
                quarter(work, 0, 5, 10, 15); quarter(work, 1, 6, 11, 12); quarter(work, 2, 7, 8, 13); quarter(work, 3, 4, 9, 14)
            }
            for (i in 0 until 16) put32(stream, i * 4, (work[i] + state[i]).toLong() and 0xFFFFFFFFL)
            val end = minOf(offset + 64, data.size)
            for (i in offset until end) out[i] = (data[i].toInt() xor stream[i - offset].toInt()).toByte()
            offset += 64
            block++
        }
        return out
    }

    private fun quarter(s: IntArray, a: Int, b: Int, c: Int, d: Int) {
        s[a] += s[b]; s[d] = Integer.rotateLeft(s[d] xor s[a], 16)
        s[c] += s[d]; s[b] = Integer.rotateLeft(s[b] xor s[c], 12)
        s[a] += s[b]; s[d] = Integer.rotateLeft(s[d] xor s[a], 8)
        s[c] += s[d]; s[b] = Integer.rotateLeft(s[b] xor s[c], 7)
    }

    private fun le32(b: ByteArray, o: Int): Long =
        (b[o].toLong() and 0xFF) or ((b[o + 1].toLong() and 0xFF) shl 8) or
            ((b[o + 2].toLong() and 0xFF) shl 16) or ((b[o + 3].toLong() and 0xFF) shl 24)

    private fun put16(b: ByteArray, o: Int, v: Int) {
        b[o] = v.toByte(); b[o + 1] = (v ushr 8).toByte()
    }

    private fun put32(b: ByteArray, o: Int, v: Long) {
        b[o] = v.toByte(); b[o + 1] = (v ushr 8).toByte(); b[o + 2] = (v ushr 16).toByte(); b[o + 3] = (v ushr 24).toByte()
    }
}
