package com.olbyine.music.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadGateTest {
    private fun run(limit: Int, block: suspend Scene.() -> Unit) = runBlocking {
        val gate = DownloadGate(limit)
        val started = mutableListOf<Int>()
        val ends = List(8) { CompletableDeferred<Unit>() }
        val jobs = ends.mapIndexed { index, end -> launch { gate.withSlot { started += index; end.await() } } }
        val scene = Scene(gate, started, ends, jobs)
        scene.settle()
        scene.block()
        jobs.forEach { it.cancelAndJoin() }
    }

    private class Scene(val gate: DownloadGate, val started: List<Int>, val ends: List<CompletableDeferred<Unit>>, val jobs: List<Job>) {
        suspend fun settle() = repeat(20) { yield() }
    }

    @Test
    fun keepsLimitAndOrder() = run(2) {
        assertEquals(listOf(0, 1), started)
        ends[1].complete(Unit); settle()
        assertEquals(listOf(0, 1, 2), started)
    }

    @Test
    fun zeroMeansUnlimited() = run(0) { assertEquals(8, started.size) }

    @Test
    fun cancelledWaiterLeavesQueueWithoutTakingSlot() = run(1) {
        jobs[1].cancelAndJoin()
        assertEquals(listOf(0), started)
        jobs[0].cancelAndJoin(); settle()
        assertEquals(listOf(0, 2), started)
    }

    @Test
    fun limitChangesWhileRunning() = run(1) {
        gate.setLimit(3); settle()
        assertEquals(listOf(0, 1, 2), started)
        gate.setLimit(1)
        ends[0].complete(Unit); ends[1].complete(Unit); settle()
        assertEquals(listOf(0, 1, 2), started)
        ends[2].complete(Unit); settle()
        assertEquals(listOf(0, 1, 2, 3), started)
        gate.setLimit(0); settle()
        assertEquals(8, started.size)
    }
}
