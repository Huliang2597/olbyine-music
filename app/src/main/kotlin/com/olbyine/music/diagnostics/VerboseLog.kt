package com.olbyine.music.diagnostics

import android.os.Process
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object VerboseLog {
    const val MAX_BYTES = 20 * 1024 * 1024
    private const val MAX_LINE = 8_000

    private val lock = Any()
    private val stamp = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    private val pid = Process.myPid()
    private var directory: File? = null
    private var recording = false
    private var detailed = false

    fun install(dir: File) {
        directory = dir
        if (!dir.isDirectory) dir.mkdirs()
    }

    fun configure(recording: Boolean, detailed: Boolean) {
        this.recording = recording
        this.detailed = detailed
    }

    fun detail(build: () -> String): String = if (detailed) build() else "-"

    fun v(tag: String, message: String) {
        Log.v(tag, message)
        write('V', tag, message, null)
    }

    fun d(tag: String, message: String) {
        Log.d(tag, message)
        write('D', tag, message, null)
    }

    fun i(tag: String, message: String) {
        Log.i(tag, message)
        write('I', tag, message, null)
    }

    fun w(tag: String, message: String, error: Throwable? = null) {
        Log.w(tag, message, error)
        write('W', tag, message, error)
    }

    fun e(tag: String, message: String, error: Throwable? = null) {
        Log.e(tag, message, error)
        write('E', tag, message, error)
    }

    private fun write(level: Char, tag: String, message: String, error: Throwable?) {
        if (!recording) return
        val folder = directory ?: return
        val text = buildString {
            append(stamp.format(Date()))
            append(' ')
            append(pid)
            append(' ')
            append(Process.myTid())
            append(' ')
            append(level)
            append(' ')
            append(tag)
            append(": ")
            append(message.take(MAX_LINE))
            if (error != null) {
                append('\n')
                append(Log.getStackTraceString(error).take(MAX_LINE))
            }
            append('\n')
        }.toByteArray(Charsets.UTF_8)
        synchronized(lock) {
            runCatching {
                if (!folder.isDirectory) folder.mkdirs()
                val file = File(folder, "verbose.log")
                if (file.length() + text.size > MAX_BYTES) {
                    val older = File(folder, "verbose.old.log")
                    if (older.exists()) older.delete()
                    file.renameTo(older)
                }
                file.appendBytes(text)
            }
        }
    }
}
