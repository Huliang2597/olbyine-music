// Added by Olbyine.
package io.github.zennmn.lyrickt

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import java.util.concurrent.Executors

/**
 * Measured rows of one list. A worker measures the rows of a song before the list needs them, and a row that
 * leaves the screen keeps its measurement, so binding, scrolling and reflowing do not measure the same text
 * again on the UI thread. A row that is missing here is measured by its view as before.
 */
internal class LyricRowStore(
    context: Context,
    theme: LyricInkTheme,
    glyphInk: LyricGlyphInk.Cache,
) {
    /** What a worker needs to know about a row. Whether an annotation really shows is decided by the row. */
    class Request(
        val line: LyricLine?,
        val timing: String,
        val credits: String,
        val attribution: String,
        val translation: Boolean,
        val pronunciation: Boolean,
        val fontWeight: Int,
        val backgroundAbove: Boolean,
        val typography: LyricTypography,
        val typefaceRevision: Int,
        val width: Int,
    )

    private val rows = object : LinkedHashMap<LyricInkView.RowKey, LyricInkView.MeasuredRow>(64, .75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<LyricInkView.RowKey, LyricInkView.MeasuredRow>?,
        ): Boolean = size > MAX_ROWS
    }
    private val lent = HashSet<LyricInkView.RowKey>()
    private var generation = 0

    // Never attached. Only the worker binds and measures it.
    private val measurer = LyricInkView(context, theme, glyphInk)

    /** A view owns the returned row until it gives it back. */
    fun take(key: LyricInkView.RowKey): LyricInkView.MeasuredRow? = synchronized(rows) {
        rows.remove(key)?.also { lent += key }
    }

    fun own(key: LyricInkView.RowKey) {
        synchronized(rows) { lent += key }
    }

    fun give(row: LyricInkView.MeasuredRow) {
        synchronized(rows) {
            lent -= row.key
            rows[row.key] = row
        }
    }

    /** Measures [requests] in order, replacing what was queued before. [ready] runs after the first [first] rows. */
    fun measure(requests: List<Request>, first: Int = 0, ready: (() -> Unit)? = null) {
        val mine = synchronized(rows) { ++generation }
        worker.execute {
            var pending = ready
            try {
                for ((index, request) in requests.withIndex()) {
                    if (index >= first) pending?.let { mainThread.post(it); pending = null }
                    // A caller that waits for its first rows gets them even after a newer request.
                    if (pending == null && synchronized(rows) { generation } != mine) break
                    measurer.configureFor(request)
                    measureOnce(request.width)
                    if (measurer.opensBackground) {
                        measurer.openBackground()
                        measureOnce(request.width)
                    }
                }
            } catch (_: Throwable) {
                // The view repeats the work and reports its own error.
            }
            pending?.let { mainThread.post(it) }
        }
    }

    private fun measureOnce(width: Int) {
        val key = measurer.rowKey(width)
        if (synchronized(rows) { key in rows || key in lent }) return
        val row = measurer.measureRow(key)
        LyricWork.earlyRows.incrementAndGet()
        synchronized(rows) { if (key !in lent) rows.getOrPut(key) { row } }
    }

    private companion object {
        const val MAX_ROWS = 240
        val mainThread by lazy { Handler(Looper.getMainLooper()) }
        val worker = Executors.newSingleThreadExecutor { work ->
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT)
                work.run()
            }, "LyricKt rows").apply { isDaemon = true }
        }
    }
}
