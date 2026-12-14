package com.olbyine.music.ui.headphone

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 耳机型号库：来自 GitHub 开源项目 AutoEq（jaakkopasanen/AutoEq）的结果索引，
 * 收录了 8000 多款耳机的标准名称（品牌 + 型号）。用来把用户随手输入的 “bunny”
 * 联想成 “Tanchjim Bunny”，搜图时带上品牌名，结果准确得多。
 * 索引走 jsDelivr 镜像（国内可访问），缓存在本地 30 天。
 */
object HeadphoneCatalog {
    private val SOURCES = listOf(
        "https://cdn.jsdelivr.net/gh/jaakkopasanen/AutoEq@master/results/INDEX.md",
        "https://fastly.jsdelivr.net/gh/jaakkopasanen/AutoEq@master/results/INDEX.md",
        "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/INDEX.md",
    )
    // v2：每行「名称\t类型」，类型取自 AutoEq 结果路径里的 in-ear / over-ear / earbud
    private const val CACHE = "autoeq_names_v2.txt"
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    }

    @Volatile private var names: List<String>? = null
    @Volatile private var keys: List<String>? = null
    @Volatile private var forms: Map<String, String> = emptyMap()

    fun loaded(): Boolean = names != null

    suspend fun load(context: Context): List<String> = withContext(Dispatchers.IO) {
        names?.let { return@withContext it }
        val file = File(context.filesDir, CACHE)
        val fresh = file.exists() && System.currentTimeMillis() - file.lastModified() < 30L * 86_400_000L
        var rows = if (file.exists()) file.readLines().filter { it.isNotBlank() } else emptyList()
        if (!fresh || rows.isEmpty()) {
            val downloaded = download()
            if (downloaded.isNotEmpty()) {
                rows = downloaded
                runCatching { file.writeText(downloaded.joinToString("\n")) }
            }
        }
        val list = rows.map { it.substringBefore('\t') }
        forms = rows.mapNotNull { row -> row.split('\t').takeIf { it.size > 1 && it[1].isNotBlank() }?.let { norm(it[0]) to it[1] } }.toMap()
        names = list
        keys = list.map(::norm)
        list
    }

    private fun download(): List<String> {
        for (url in SOURCES) {
            val text = runCatching {
                client.newCall(Request.Builder().url(url).build()).execute().use { if (it.isSuccessful) it.body?.string() else null }
            }.getOrNull() ?: continue
            val out = LinkedHashMap<String, String>()
            text.lineSequence().forEach { line ->
                if (!line.startsWith("- [")) return@forEach
                val name = line.substring(3).substringBefore("](").substringBefore(" (").trim()
                val path = line.substringAfter("](").lowercase()
                val form = when {
                    "in-ear" in path -> "in-ear"
                    "earbud" in path -> "earbud"
                    "over-ear" in path || "on-ear" in path -> "over-ear"
                    else -> ""
                }
                if (name.length in 2..80 && (out[name].isNullOrBlank())) out[name] = form
            }
            if (out.size > 100) return out.map { (name, form) -> "$name\t$form" }
        }
        return emptyList()
    }

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /** 按输入联想标准型号：整词开头匹配优先，其次包含，越短越靠前。 */
    fun suggest(query: String, limit: Int = 6): List<String> {
        val list = names ?: return emptyList()
        val k = keys ?: return emptyList()
        val q = norm(query)
        if (q.length < 2) return emptyList()
        val words = query.lowercase().split(' ', '-', '_').filter { it.isNotBlank() }
        return list.indices.asSequence()
            .filter { k[it].contains(q) || words.all { w -> list[it].lowercase().contains(w) } }
            .sortedWith(
                compareBy<Int>(
                    { if (k[it] == q) 0 else 1 },
                    { i -> if (list[i].lowercase().split(' ').any { w -> norm(w).startsWith(q) }) 0 else 1 },
                    { list[it].length },
                ),
            )
            .take(limit).map { list[it] }.toList()
    }

    /** 按型号猜耳机外形：先看名字里的关键词，再查 AutoEq 里这款是入耳、头戴还是平头。 */
    fun guessShape(name: String): HeadphoneShape {
        val lower = name.lowercase()
        val tws = listOf("airpods", "buds", "tws", "pods", "wf-", "freebuds", "真无线", "liberty", "earfun free", "galaxy buds", "pixel buds")
        if (tws.any { it in lower }) return HeadphoneShape.TWS
        val onEar = listOf("on-ear", "on ear", "porta pro", "ksc", "grado", "beats solo", "压耳")
        if (onEar.any { it in lower }) return HeadphoneShape.ON_EAR
        if (listOf("平头", "earbud").any { it in lower }) return HeadphoneShape.EARBUD
        if (listOf("iem", "in-ear", "入耳", "耳塞").any { it in lower }) return HeadphoneShape.IN_EAR
        val key = norm(canonical(name))
        return when (forms[key] ?: forms[norm(name)]) {
            "in-ear" -> HeadphoneShape.IN_EAR
            "earbud" -> HeadphoneShape.EARBUD
            "over-ear" -> HeadphoneShape.OVER_EAR
            else -> if (listOf("头戴", "headphone", "wh-", "hd", "dt ", "ath-m").any { it in lower }) HeadphoneShape.OVER_EAR else HeadphoneShape.IN_EAR
        }
    }

    /** 最贴近的标准名称（用于搜图）；库里没有就原样返回。 */
    fun canonical(query: String): String = suggest(query, 1).firstOrNull()?.takeIf {
        norm(it).contains(norm(query))
    } ?: query

    /**
     * 自动识别当前连着的耳机：蓝牙耳机、USB 耳机能从系统音频设备拿到名字；
     * 插在小尾巴上的有线耳机是模拟信号，读不到，只能手动填。
     */
    fun detectConnected(context: Context): List<String> {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return emptyList()
        val wanted = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_HEARING_AID,
        )
        val own = android.os.Build.MODEL.lowercase()
        return runCatching { audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList() }.getOrDefault(emptyList())
            .filter { it.type in wanted }
            .mapNotNull { it.productName?.toString()?.trim() }
            .filter { it.isNotBlank() && it.lowercase() != own }
            .distinct()
    }
}
