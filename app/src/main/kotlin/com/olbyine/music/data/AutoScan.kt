package com.olbyine.music.data

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/** 启动时自动扫描的范围：整个文件夹，还是只看之前挑过的几个子文件夹。 */
internal object AutoScanScope {
    /** 手动扫描时选的一项；[documentId] 为空表示整个文件夹 */
    data class Pick(val tree: String, val documentId: String?, val name: String)

    data class Memory(val wholes: Set<String>, val parts: Set<String>)

    /** 整个扫过的文件夹一直按整个算，之后再单独挑子文件夹也不缩小范围 */
    fun remember(wholes: Set<String>, parts: Set<String>, picked: List<Pick>): Memory {
        val nextWholes = wholes + picked.filter { it.documentId == null }.map { it.tree }
        val nextParts = parts + picked.filter { it.documentId != null }.map { encode(it) }
        return Memory(nextWholes, nextParts.filterNot { part -> nextWholes.any { belongsTo(part, it) } }.toSet())
    }

    /** 没有记录的文件夹（刚添加，或是旧版本里添加的）看整个 */
    fun targets(tree: String, wholes: Set<String>, parts: Set<String>): List<Pick> {
        val whole = listOf(Pick(tree, null, ""))
        if (tree in wholes) return whole
        return parts.filter { belongsTo(it, tree) }.map(::decode).distinctBy { it.documentId }.ifEmpty { whole }
    }

    fun belongsTo(part: String, tree: String): Boolean = part.substringBefore(SEPARATOR) == tree

    private fun encode(pick: Pick) = listOf(pick.tree, pick.documentId.orEmpty(), pick.name).joinToString(SEPARATOR)

    private fun decode(part: String): Pick {
        val fields = part.split(SEPARATOR, limit = 3)
        return Pick(fields[0], fields.getOrNull(1), fields.getOrNull(2).orEmpty())
    }

    private const val SEPARATOR = "\n"
}

/**
 * 记住扫描时处理过的文件，自动扫描只导入没见过的：从音乐库删掉的、判定重复的、太短的都不会每次启动又冒出来，
 * 也不用每次重新读一遍它们的信息。只存地址的 8 字节摘要。
 */
internal class ScanMemory(private val file: File) {
    private val seen: HashSet<Long> by lazy { load() }

    @Synchronized
    fun has(key: String): Boolean = digest(key) in seen

    @Synchronized
    fun add(keys: Collection<String>) {
        val fresh = keys.map(::digest).distinct().filter { it !in seen }
        if (fresh.isEmpty()) return
        seen += fresh
        runCatching {
            // 上次没写完整的尾巴先截掉，不然后面的记录全会错位
            if (file.length() % 8 != 0L) java.io.RandomAccessFile(file, "rw").use { it.setLength(file.length() / 8 * 8) }
            DataOutputStream(FileOutputStream(file, true).buffered()).use { out -> fresh.forEach(out::writeLong) }
        }
    }

    private fun load(): HashSet<Long> {
        val count = (file.length() / 8).toInt()
        val result = HashSet<Long>(count * 2)
        if (count == 0) return result
        runCatching { DataInputStream(file.inputStream().buffered()).use { input -> repeat(count) { result += input.readLong() } } }
        return result
    }

    private fun digest(key: String): Long {
        val bytes = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        var value = 0L
        for (i in 0 until 8) value = (value shl 8) or (bytes[i].toLong() and 0xFF)
        return value
    }
}
