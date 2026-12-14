package com.olbyine.music.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DiagnosticLogStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun deviceRebootCannotReviveTheOldDeadline() {
        val directory = folder.newFolder()
        var now = 2_000_000_000_000L
        var uptime = 100_000L
        var boot = 10
        DiagnosticLogStore(directory, { now }, { uptime }, { boot }).start()
        uptime = 100L
        boot++
        now += 1_000
        val restored = DiagnosticLogStore(directory, { now }, { uptime }, { boot })
        assertFalse(restored.snapshot().recording)
        assertTrue(restored.snapshot().reason == DiagnosticStopReason.EXPIRED)
        assertTrue(restored.start().recording)
    }

    @Test
    fun rollbackAndProcessRestartCannotExtendOriginalDeadline() {
        val hour = 60L * 60 * 1000
        val directory = folder.newFolder()
        var now = 2_000_000_000_000L
        var uptime = 100L
        val initial = DiagnosticLogStore(directory, { now }, { uptime })
        initial.start()
        uptime += 2 * hour
        now += hour
        val restored = DiagnosticLogStore(directory, { now }, { uptime })
        assertTrue(restored.snapshot().recording)
        uptime += 22 * hour
        now += 22 * hour
        restored.record(DiagnosticEvent.PLAYBACK_STATE, 91, 1)
        assertFalse(restored.snapshot().recording)
        assertTrue(restored.snapshot().reason == DiagnosticStopReason.EXPIRED)
        assertFalse(String(restored.export()!!, Charsets.UTF_8).contains("PLAYBACK_STATE 91 1"))
    }

    @Test
    fun monotonicDeadlineStopsWhenWallClockUnderreportsElapsedTime() {
        var now = 2_000_000_000_000L
        var uptime = 100L
        val store = DiagnosticLogStore(folder.newFolder(), { now }, { uptime })
        store.start()
        now += 1_000
        uptime += DiagnosticLogStore.SESSION_MS
        store.record(DiagnosticEvent.PLAYBACK_STATE, 77, 1)
        assertFalse(store.snapshot().recording)
        assertTrue(store.snapshot().reason == DiagnosticStopReason.EXPIRED)
        assertFalse(String(store.export()!!, Charsets.UTF_8).contains("PLAYBACK_STATE 77 1"))
    }

    @Test
    fun concurrentWritersProduceOnlyCompleteTypedEvents() {
        val store = DiagnosticLogStore(folder.newFolder())
        store.start()
        val workers = (1..4).map { code ->
            Thread { repeat(50) { store.record(DiagnosticEvent.PLAYBACK_ERROR, code, 0) } }.apply { start() }
        }
        workers.forEach { it.join() }
        val events = String(store.export()!!, Charsets.UTF_8).lineSequence().filter { it.firstOrNull()?.isDigit() == true }.toList()
        assertTrue(events.size == 201)
        assertTrue(events.all { Regex("[0-9]+ [A-Z_]+ -?[0-9]+ -?[0-9]+").matches(it) })
    }

    @Test
    fun storageFailureStopsWithoutThrowing() {
        val directory = folder.newFolder()
        directory.delete()
        directory.writeText("blocked")
        val store = DiagnosticLogStore(directory)
        assertFalse(store.start().recording)
        assertTrue(store.snapshot().reason == DiagnosticStopReason.IO_ERROR)
        assertTrue(store.export() == null)
        store.record(DiagnosticEvent.PLAYBACK_STATE, 1, 0)
    }

    @Test
    fun boundsTheFileAtTwoMiBWhileKeepingLatestEvents() {
        val directory = folder.newFolder()
        val store = DiagnosticLogStore(directory)
        store.start()
        val log = java.io.File(directory, "diagnostic.log")
        val limit = 2 * 1024 * 1024
        val line = "1000000000000 PLAYBACK_STATE 1 0\n"
        val header = log.readText()
        val body = line.repeat((limit - header.toByteArray().size) / line.length)
        log.writeText(header + body)
        val restored = DiagnosticLogStore(directory)
        repeat(100) { restored.record(DiagnosticEvent.PLAYBACK_STATE, 92, 1) }
        assertTrue(log.length() <= limit)
        val exported = restored.export()!!
        assertTrue(exported.size <= limit)
        assertTrue(String(exported, Charsets.UTF_8).startsWith("Olbyine diagnostic log v1"))
        assertTrue(String(exported, Charsets.UTF_8).contains("PLAYBACK_STATE 92 1"))
        assertTrue(restored.snapshot().recording)
    }

    @Test
    fun expiresAtTwentyFourHoursEvenAfterRestart() {
        val directory = folder.newFolder()
        val store = DiagnosticLogStore(directory)
        store.start()
        val metadata = java.io.File(directory, "session.state")
        val lines = metadata.readLines().toMutableList()
        lines[1] = (System.currentTimeMillis() - 24L * 60 * 60 * 1000 - 1_000).toString()
        metadata.writeText(lines.joinToString("\n") + "\n")
        val restored = DiagnosticLogStore(directory)
        assertFalse(restored.snapshot().recording)
        assertTrue(restored.snapshot().reason == DiagnosticStopReason.EXPIRED)
        val expired = restored.export()!!
        restored.record(DiagnosticEvent.PLAYBACK_STATE, 82, 1)
        assertTrue(expired.contentEquals(restored.export()!!))
    }

    @Test
    fun survivesProcessRestartWithoutClearingAndNewSessionClearsOldEvents() {
        val directory = folder.newFolder()
        val store = DiagnosticLogStore(directory)
        store.start()
        store.record(DiagnosticEvent.PLAYBACK_STATE, 73, 1)
        val before = store.export()!!
        val restored = DiagnosticLogStore(directory)
        assertTrue(restored.snapshot().recording)
        assertTrue(before.contentEquals(restored.export()!!))
        restored.start()
        assertTrue(String(restored.export()!!, Charsets.UTF_8).contains("PLAYBACK_STATE 73 1"))
        restored.stop()
        restored.start()
        assertFalse(String(restored.export()!!, Charsets.UTF_8).contains("PLAYBACK_STATE 73 1"))
    }

    @Test
    fun staysOffUntilExplicitlyStartedAndKeepsStoppedRecording() {
        val store = DiagnosticLogStore(folder.newFolder())
        assertFalse(store.snapshot().recording)
        assertTrue(store.export() == null)
        store.record(DiagnosticEvent.PLAYBACK_STATE, 3, 1)
        assertTrue(store.export() == null)
        assertTrue(store.start().recording)
        store.record(DiagnosticEvent.PLAYBACK_STATE, 3, 1)
        assertTrue(String(store.export()!!, Charsets.UTF_8).contains("PLAYBACK_STATE 3 1"))
        assertFalse(store.stop().recording)
        val stopped = store.export()!!
        store.record(DiagnosticEvent.PLAYBACK_STATE, 2, 0)
        assertTrue(stopped.contentEquals(store.export()!!))
    }
}
