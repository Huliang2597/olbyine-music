// Added by Olbyine.
package io.github.zennmn.lyrickt

import java.util.concurrent.atomic.AtomicLong

/** Running totals of the lyric work, for a host that records where slow frames come from. */
public object LyricWork {
    /** Rows measured on the calling thread. */
    public val rows: AtomicLong = AtomicLong()
    public val rowNanos: AtomicLong = AtomicLong()

    /** Rows a worker measured before they were needed. */
    public val earlyRows: AtomicLong = AtomicLong()

    /** Glyphs a draw pass had to draw itself, and the ones a worker had ready before. */
    public val lateInks: AtomicLong = AtomicLong()
    public val lateInkNanos: AtomicLong = AtomicLong()
    public val earlyInks: AtomicLong = AtomicLong()

    internal inline fun <T> timed(count: AtomicLong, nanos: AtomicLong, block: () -> T): T {
        val started = System.nanoTime()
        try {
            return block()
        } finally {
            count.incrementAndGet()
            nanos.addAndGet(System.nanoTime() - started)
        }
    }
}
