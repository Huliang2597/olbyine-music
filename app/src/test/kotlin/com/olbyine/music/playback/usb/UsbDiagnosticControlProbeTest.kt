package com.olbyine.music.playback.usb

import com.olbyine.music.diagnostics.UsbDiagnosticEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbDiagnosticControlProbeTest {
    private fun alt() = UacAlt(1, 1, 2, 1, true, 2, 3, 24, emptyList(), null, 1, 288, 1, 1, 0x82, 4)
    private fun topology() = UacTopology(2, 0, listOf(alt()), mapOf(1 to 10), setOf(10), emptyMap(), emptyMap(), listOf(
        UacFeatureUnit(2, 1, true, true, listOf(1, 2), listOf(1, 2)),
    ), mapOf(10 to 7))

    @Test
    fun cancellationStopsRemainingReadbacks() {
        var current = true
        var requests = 0
        val events = mutableListOf<UsbDiagnosticEvent>()
        UsbDiagnosticControlProbe.run(topology(), alt(), true, { current },
            { _, _, _, _, _, _, _ -> requests++; current = false; -1 },
            { event, _, _ -> events += event },
        )
        assertEquals(1, requests)
        assertTrue(events.none { it == UsbDiagnosticEvent.VOLUME_READ || it == UsbDiagnosticEvent.MUTE_READ })
    }

    @Test
    fun unsupportedClockReadIsNotReportedAsValid() {
        val base = topology().copy(clockControls = mapOf(10 to 0))
        var requests = 0
        val events = mutableListOf<Triple<UsbDiagnosticEvent, Long, Long>>()
        UsbDiagnosticControlProbe.run(base, alt(), false, { true },
            { _, _, _, _, _, _, _ -> requests++; -1 },
            { event, first, second -> events += Triple(event, first, second) },
        )
        assertEquals(0, requests)
        assertTrue(events.contains(Triple(UsbDiagnosticEvent.CLOCK_READ, 10L, -2L)))
        assertTrue(events.contains(Triple(UsbDiagnosticEvent.CLOCK_VALIDITY, 10L, -2L)))
    }

    @Test
    fun failedSelectorDoesNotInventClockSource() {
        val base = topology().copy(terminalClock = mapOf(1 to 20), clockSelectors = mapOf(20 to listOf(10)), clockSelectorControls = mapOf(20 to 1))
        val events = mutableListOf<Triple<UsbDiagnosticEvent, Long, Long>>()
        UsbDiagnosticControlProbe.run(base, alt(), false, { true },
            { _, _, _, _, _, _, _ -> -1 },
            { event, first, second -> events += Triple(event, first, second) },
        )
        assertTrue(events.contains(Triple(UsbDiagnosticEvent.CLOCK_SELECTOR, 20L, -1L)))
        assertTrue(events.contains(Triple(UsbDiagnosticEvent.CLOCK_SOURCE, -1L, 0L)))
    }

    @Test
    fun readsClockMuteAndSignedVolumeValues() {
        val events = mutableListOf<Triple<UsbDiagnosticEvent, Long, Long>>()
        UsbDiagnosticControlProbe.run(topology(), alt(), true, { true },
            { _, _, value, index, bytes, size, _ ->
                val unit = index shr 8
                val selector = value shr 8
                val number = when {
                    unit == 10 && selector == 1 -> 44_100
                    selector == 2 && unit == 2 -> -256
                    else -> 1
                }
                repeat(size) { bytes[it] = (number shr (it * 8)).toByte() }
                size
            },
            { event, first, second -> events += Triple(event, first, second) },
        )
        assertTrue(events.contains(Triple(UsbDiagnosticEvent.CLOCK_READ, 10L, 44_100L)))
        assertTrue(events.contains(Triple(UsbDiagnosticEvent.CLOCK_VALIDITY, 10L, 1L)))
        assertTrue(events.contains(Triple(UsbDiagnosticEvent.VOLUME_READ, 2L shl 32, -256L)))
        assertTrue(events.contains(Triple(UsbDiagnosticEvent.MUTE_READ, 2L shl 32, 1L)))
    }
}
