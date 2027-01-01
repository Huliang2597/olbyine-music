// Added by Olbyine.
package io.github.neoruaa.glasmio.glass.render

import android.graphics.RuntimeShader
import android.os.Build
import android.os.Process
import androidx.annotation.RequiresApi
import io.github.neoruaa.glasmio.glass.regularGlassPrograms
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Compiling a glass program keeps the calling thread busy for milliseconds, and a page shows several surfaces at
 * once. The programs the last run created are compiled again on a worker before they are drawn. A prepared program is
 * handed out once and untouched, exactly as if it had been compiled on the spot. A miss compiles as before.
 */
object ShaderPrograms {
    private class Program {
        /** Programs this run has asked for, and the largest number an earlier run asked for. */
        var created = 0
        var known = 0
        val ready = ArrayDeque<RuntimeShader>(2)
        var broken = false
        val wanted get() = maxOf(created, known).coerceAtMost(PerSource)
    }

    private val programs = LinkedHashMap<String, Program>()
    private var prepared = 0
    private var changed = false

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun create(source: String): RuntimeShader {
        val ready = synchronized(programs) {
            val program = programs[source] ?: if (programs.size < MaximumSources) {
                Program().also { programs[source] = it }
            } else null
            program?.run {
                if (created < PerSource && ++created > known) changed = true
                ready.removeLastOrNull().also { if (ready.isEmpty()) queueSpares() }
            }
        }
        return ready ?: RuntimeShader(source)
    }

    private var sparesQueued = false
    private val spareWorker by lazy {
        Executors.newSingleThreadExecutor { work ->
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                work.run()
            }, "Glass programs").apply { isDaemon = true }
        }
    }

    /** Returning to a page creates its surfaces again, so every program in use keeps one spare. Holds the lock. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun queueSpares() {
        if (sparesQueued) return
        sparesQueued = true
        spareWorker.execute {
            // The page that took the last ones is still being drawn.
            Thread.sleep(SpareDelay)
            while (true) {
                val (source, program) = synchronized(programs) {
                    programs.entries.firstOrNull { (_, it) -> it.created > 0 && it.ready.isEmpty() && !it.broken }
                        ?.toPair().also { if (it == null) sparesQueued = false }
                } ?: break
                val spare = try {
                    RuntimeShader(source)
                } catch (_: RuntimeException) {
                    null // The draw path keeps its own compiler errors.
                }
                synchronized(programs) { if (spare == null) program.broken = true else program.ready.addLast(spare) }
            }
        }
    }

    /**
     * Run on a worker. [stamp] identifies the installed build. Another build's record still names nearly everything this
     * one will draw, so it is prepared too, but whatever this build does not ask for drops out of the next record.
     * [glass] prepares the regular glass surface when there is no record yet, and [first] whatever else a first page needs.
     */
    fun prepare(file: File, stamp: String, glass: Boolean, first: List<Pair<String, Int>> = emptyList()) {
        if (!isRuntimeShaderSupported()) return
        val recorded = read(file)
        val plan = recorded?.second ?: ((if (glass) regularGlassPrograms() else emptyList()) + first)
        val current = recorded == null || recorded.first == stamp
        synchronized(programs) {
            for ((source, count) in plan) {
                val program = programs[source] ?: if (programs.size < MaximumSources) {
                    Program().also { programs[source] = it }
                } else null
                if (current) program?.known = maxOf(program.known, count)
            }
        }
        // A first page mostly needs one or two of each, so no source waits for another one's spares.
        for (round in intArrayOf(2, PerSource)) for ((source, count) in plan) while (true) {
            synchronized(programs) {
                val program = programs[source]
                if (program == null || prepared >= MaximumPrepared ||
                    program.created + program.ready.size >= minOf(count, round)) null else program
            } ?: break
            val shader = try {
                RuntimeShader(source)
            } catch (_: RuntimeException) {
                break // Warming is optional. The draw path keeps its own compiler errors.
            }
            synchronized(programs) {
                prepared++
                programs[source]?.ready?.addLast(shader)
            }
        }
    }

    /** Run on a worker, once the pages of this run have been shown. */
    fun save(file: File, stamp: String) {
        val record = synchronized(programs) {
            if (!changed) return
            changed = false
            programs.map { (source, program) -> source to program.wanted }.filter { it.second > 0 }
        }
        val temporary = File(file.path + ".tmp")
        try {
            DataOutputStream(temporary.outputStream().buffered()).use { out ->
                out.writeInt(Magic)
                out.writeUTF(stamp)
                out.writeInt(record.size)
                for ((source, count) in record) {
                    val bytes = source.toByteArray()
                    out.writeByte(count)
                    out.writeInt(bytes.size)
                    out.write(bytes)
                }
            }
            if (!temporary.renameTo(file)) temporary.delete()
        } catch (_: IOException) {
            temporary.delete()
        }
    }

    private fun read(file: File): Pair<String, List<Pair<String, Int>>>? = try {
        DataInputStream(file.inputStream().buffered()).use { input ->
            if (input.readInt() != Magic) return null
            val stamp = input.readUTF()
            List(input.readInt().coerceIn(0, MaximumSources)) {
                val count = input.readByte().toInt().coerceIn(0, PerSource)
                val length = input.readInt()
                if (length !in 0..MaximumLength) return null
                val bytes = ByteArray(length)
                input.readFully(bytes)
                String(bytes) to count
            }.takeIf { it.isNotEmpty() }?.let { stamp to it }
        }
    } catch (_: IOException) {
        null
    }

    private const val SpareDelay = 400L
    private const val Magic = 0x4F4C5331
    private const val PerSource = 6
    private const val MaximumSources = 96
    private const val MaximumPrepared = 64
    private const val MaximumLength = 1 shl 20
}
