package com.olbyine.music.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UsbDiagnosticLogTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun usbRecordsRemainDisabledUntilStarted() {
        val store = DiagnosticLogStore(folder.newFolder())
        store.recordUsb(listOf(UsbDiagnosticRecord(UsbDiagnosticEvent.FEEDBACK_RAW, 7, 4294967295L, 4)))
        assertTrue(store.export() == null)
    }

    @Test
    fun exportsUnsignedFeedbackAndSignedErrorsWithoutTextPayloads() {
        val store = DiagnosticLogStore(folder.newFolder())
        store.start()
        store.recordUsb(listOf(
            UsbDiagnosticRecord(UsbDiagnosticEvent.FEEDBACK_RAW, 7, 4294967295L, 4),
            UsbDiagnosticRecord(UsbDiagnosticEvent.TRANSFER_ERROR, 7, 4, -71),
        ))
        val text = String(store.export()!!, Charsets.UTF_8)
        assertTrue(text.contains("USB_FEEDBACK_RAW 7 4294967295 4"))
        assertTrue(text.contains("USB_TRANSFER_ERROR 7 4 -71"))
        val records = text.lineSequence().filter { it.firstOrNull()?.isDigit() == true && it.contains(" USB_") }.toList()
        assertEquals(2, records.size)
        assertTrue(records.all { Regex("[0-9]+ USB_[A-Z_]+ [0-9]+ -?[0-9]+ -?[0-9]+").matches(it) })
    }

    @Test
    fun stoppedUsbRecordsCannotAlterTheFile() {
        val store = DiagnosticLogStore(folder.newFolder())
        store.start()
        store.recordUsb(listOf(UsbDiagnosticRecord(UsbDiagnosticEvent.STREAM, 1, 1, 0)))
        store.stop()
        val before = store.export()!!
        store.recordUsb(listOf(UsbDiagnosticRecord(UsbDiagnosticEvent.STREAM, 1, 2, 0)))
        assertTrue(before.contentEquals(store.export()!!))
    }

    @Test
    fun usbBatchRespectsExpiryAndBound() {
        var elapsed = 0L
        val directory = folder.newFolder()
        val store = DiagnosticLogStore(directory, { 2_000_000_000_000L }, { elapsed })
        store.start()
        val log = java.io.File(directory, "diagnostic.log")
        val header = log.readText()
        val line = "2000000000000 USB_TRANSFER_ERROR 1 4 -71\n"
        log.writeText(header + line.repeat((DiagnosticLogStore.MAX_BYTES - header.toByteArray().size) / line.length))
        store.recordUsb(listOf(UsbDiagnosticRecord(UsbDiagnosticEvent.FEEDBACK_RAW, 2, 4000000000L, 4)))
        assertTrue(store.export()!!.size <= DiagnosticLogStore.MAX_BYTES)
        assertTrue(String(store.export()!!).contains("USB_FEEDBACK_RAW 2 4000000000 4"))
        elapsed = DiagnosticLogStore.SESSION_MS
        store.recordUsb(listOf(UsbDiagnosticRecord(UsbDiagnosticEvent.STREAM, 99, 1, 0)))
        assertFalse(store.snapshot().recording)
        assertFalse(String(store.export()!!).contains("USB_STREAM 99"))
    }
}
