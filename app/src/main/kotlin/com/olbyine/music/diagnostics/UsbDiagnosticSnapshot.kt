package com.olbyine.music.diagnostics

internal class UsbDiagnosticSnapshot(private val values: LongArray) {
    val valid: Boolean get() = values.size == 40 && values[0] == 1L

    fun records(stream: Int, sequence: Long, timeMs: Long): List<UsbDiagnosticRecord> {
        if (!valid) return emptyList()
        return buildList {
            add(UsbDiagnosticRecord(UsbDiagnosticEvent.SAMPLE, stream, sequence, timeMs))
            for (index in 1 until values.size) {
                add(UsbDiagnosticRecord(UsbDiagnosticEvent.NATIVE, stream, index.toLong(), values[index]))
            }
            add(UsbDiagnosticRecord(UsbDiagnosticEvent.FEEDBACK_RAW, stream, values[16], values[17]))
        }
    }
}
