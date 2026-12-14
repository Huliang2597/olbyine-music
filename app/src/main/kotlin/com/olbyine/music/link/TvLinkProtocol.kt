package com.olbyine.music.link

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.olbyine.music.data.LyricLine
import com.olbyine.music.data.LyricWord
import com.olbyine.music.data.LyricsDocument
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.Writer
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * 手机和电视之间的局域网协议：一条 TCP 连接，每行一个 JSON。
 *
 * 手机 → 电视：hello（配对）、track（换歌，带转发地址和歌词）、lyrics（歌词晚到时补发）、
 * state（播放/暂停）、seek（手机上拖了进度）、stop、volume。
 * 电视 → 手机：welcome / denied（配对结果）、status（每秒报一次进度）、remote（遥控器按键）、bye。
 *
 * 声音以电视为准：手机静音跟着电视的进度走，所以电视那边不会因为对时而跳音。
 */
internal object TvLinkProtocol {
    const val SERVICE_TYPE = "_olbyine._tcp."
    const val VERSION = 1

    fun deviceName(context: Context): String =
        runCatching { Settings.Global.getString(context.contentResolver, "device_name") }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: runCatching { Settings.Secure.getString(context.contentResolver, "bluetooth_name") }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: listOf(Build.MANUFACTURER, Build.MODEL).filter { it.isNotBlank() }.distinct().joinToString(" ").ifBlank { "Olbyine" }

    fun send(writer: Writer, message: JSONObject) {
        synchronized(writer) {
            writer.write(message.toString())
            writer.write("\n")
            writer.flush()
        }
    }

    fun read(reader: BufferedReader): JSONObject? {
        while (true) {
            val line = reader.readLine() ?: return null
            if (line.isBlank()) continue
            return runCatching { JSONObject(line) }.getOrNull() ?: continue
        }
    }

    fun message(type: String, block: JSONObject.() -> Unit = {}): JSONObject = JSONObject().put("t", type).apply(block)

    /** 本机在局域网里的 IPv4 地址，电视界面上显示给用户手动输入用。 */
    fun localAddress(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .sortedBy { iface -> if (iface.name.startsWith("wlan") || iface.name.startsWith("eth")) 0 else 1 }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress && it.isSiteLocalAddress }
            ?.hostAddress
    }.getOrNull()

    fun hostLiteral(address: InetAddress): String {
        val raw = address.hostAddress.orEmpty().substringBefore('%')
        return if (raw.contains(':')) "[$raw]" else raw
    }

    fun encodeLyrics(document: LyricsDocument): JSONObject = JSONObject().apply {
        put("sync", document.isSynchronized)
        document.rawTtml?.let { put("ttml", it) }
        put("lines", JSONArray().apply {
            document.lines.forEach { line ->
                put(JSONObject().apply {
                    put("s", line.startMs)
                    put("e", line.endMs)
                    put("x", line.text)
                    line.translation?.let { put("tr", it) }
                    line.romanization?.let { put("ro", it) }
                    if (line.words.isNotEmpty()) {
                        put("w", JSONArray().apply {
                            line.words.forEach { word -> put(JSONArray().put(word.text).put(word.startMs).put(word.endMs)) }
                        })
                    }
                })
            }
        })
    }

    fun decodeLyrics(json: JSONObject?, trackId: String): LyricsDocument {
        if (json == null) return LyricsDocument.Empty.copy(trackId = trackId)
        val rows = json.optJSONArray("lines") ?: JSONArray()
        val lines = (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val words = row.optJSONArray("w")?.let { array ->
                (0 until array.length()).mapNotNull { at ->
                    val word = array.optJSONArray(at) ?: return@mapNotNull null
                    LyricWord(word.optString(0), word.optLong(1), word.optLong(2))
                }
            }.orEmpty()
            LyricLine(
                startMs = row.optLong("s"),
                endMs = row.optLong("e"),
                text = row.optString("x"),
                translation = row.optString("tr").takeIf { row.has("tr") },
                romanization = row.optString("ro").takeIf { row.has("ro") },
                words = words,
            )
        }
        return LyricsDocument(
            lines = lines,
            isSynchronized = json.optBoolean("sync", true),
            rawTtml = json.optString("ttml").takeIf { json.has("ttml") && it.isNotBlank() },
            trackId = trackId,
        )
    }
}
