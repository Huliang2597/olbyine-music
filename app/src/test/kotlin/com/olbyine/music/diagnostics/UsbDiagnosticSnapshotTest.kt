package com.olbyine.music.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbDiagnosticSnapshotTest {
    @Test
    fun rejectsTruncatedAndUnknownNativeSchemas() {
        assertTrue(UsbDiagnosticSnapshot(longArrayOf(1, 0)).records(1, 1, 500).isEmpty())
        val values = LongArray(40)
        values[0] = 2
        assertTrue(UsbDiagnosticSnapshot(values).records(1, 1, 500).isEmpty())
    }

    @Test
    fun preservesLargeCountersRawFeedbackAndNegativeSentinels() {
        val values = LongArray(40)
        values[0] = 1
        values[4] = 10_000_000_000L
        values[16] = 4_294_967_295L
        values[17] = 4
        values[19] = -1
        values[35] = -71
        val records = UsbDiagnosticSnapshot(values).records(23, 8, 1200)
        assertEquals(41, records.size)
        assertTrue(records.all { it.stream == 23 })
        assertEquals(UsbDiagnosticRecord(UsbDiagnosticEvent.SAMPLE, 23, 8, 1200), records.first())
        assertEquals(UsbDiagnosticRecord(UsbDiagnosticEvent.NATIVE, 23, 4, 10_000_000_000L), records[4])
        assertEquals(UsbDiagnosticRecord(UsbDiagnosticEvent.NATIVE, 23, 19, -1), records[19])
        assertEquals(UsbDiagnosticRecord(UsbDiagnosticEvent.NATIVE, 23, 35, -71), records[35])
        assertEquals(UsbDiagnosticRecord(UsbDiagnosticEvent.FEEDBACK_RAW, 23, 4_294_967_295L, 4), records.last())
    }
}
