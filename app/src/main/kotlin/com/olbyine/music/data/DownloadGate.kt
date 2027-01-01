package com.olbyine.music.data

import kotlinx.coroutines.CompletableDeferred

/** 限制同时下载的数量：名额满了就按先来后到排队；数量可以随时改，0 表示不限制 */
class DownloadGate(limit: Int) {
    private var limit = limit
    private var active = 0
    private val waiting = ArrayDeque<CompletableDeferred<Unit>>()

    /** 调大后立刻放行排队的；调小不打断正在下载的，等它们下完再按新数量来 */
    @Synchronized
    fun setLimit(value: Int) {
        limit = value
        admit()
    }

    /** 拿到名额才执行 [block]；排队时协程被取消就自动退出队伍 */
    suspend fun <T> withSlot(block: suspend () -> T): T {
        val ticket = CompletableDeferred<Unit>()
        synchronized(this) {
            waiting.addLast(ticket)
            admit()
        }
        try {
            ticket.await()
            return block()
        } finally {
            leave(ticket)
        }
    }

    @Synchronized
    private fun leave(ticket: CompletableDeferred<Unit>) {
        // 不在队伍里说明已经拿到过名额，要还回来
        if (!waiting.remove(ticket)) active--
        admit()
    }

    private fun admit() {
        while (waiting.isNotEmpty() && (limit <= 0 || active < limit)) {
            active++
            waiting.removeFirst().complete(Unit)
        }
    }

    companion object {
        const val DEFAULT_LIMIT = 3
        val OPTIONS = listOf(1 to "1", 2 to "2", 3 to "3", 4 to "4", 5 to "5", 10 to "10", 0 to "无限制")
    }
}
