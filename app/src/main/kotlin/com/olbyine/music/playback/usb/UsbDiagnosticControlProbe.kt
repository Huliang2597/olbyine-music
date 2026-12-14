package com.olbyine.music.playback.usb

import com.olbyine.music.diagnostics.UsbDiagnosticEvent

internal object UsbDiagnosticControlProbe {
    fun run(
        topology: UacTopology,
        alt: UacAlt,
        includeVolume: Boolean,
        current: () -> Boolean,
        transfer: (Int, Int, Int, Int, ByteArray, Int, Int) -> Int,
        emit: (UsbDiagnosticEvent, Long, Long) -> Unit,
    ) {
        fun read(unit: Int, selector: Int, channel: Int, size: Int, uac2: Boolean): Pair<Int, Long> {
            if (!current()) return -1 to -1L
            val data = ByteArray(size)
            val result = transfer(0xA1, if (uac2) 1 else 0x81, (selector shl 8) or channel, (unit shl 8) or topology.controlInterface, data, size, 300)
            var number = 0L
            if (result == size) repeat(size) { number = number or ((data[it].toLong() and 255) shl (it * 8)) }
            return result to if (result == size) number else -1L
        }
        fun event(event: UsbDiagnosticEvent, first: Long, second: Long) {
            if (current()) emit(event, first, second)
        }
        if (alt.uacVersion == 2) {
            var id = topology.terminalClock[alt.terminalLink] ?: topology.clockSources.firstOrNull()
            val visited = HashSet<Int>()
            while (id != null && id !in topology.clockSources && visited.add(id) && visited.size <= 6 && current()) {
                val inputs = topology.clockSelectors[id]
                if (inputs != null) {
                    val readable = (topology.clockSelectorControls[id] ?: 0) and 1 != 0
                    val (result, pin) = if (readable) read(id, 1, 0, 1, true) else -1 to -2L
                    event(UsbDiagnosticEvent.CLOCK_SELECTOR, id.toLong(), pin)
                    id = if (result == 1) inputs.getOrNull(pin.toInt() - 1) else null
                } else {
                    val source = topology.clockMultipliers[id]
                    if (source != null) {
                        event(UsbDiagnosticEvent.CLOCK_MULTIPLIER, id.toLong(), source.toLong())
                        val controls = topology.clockMultiplierControls[id] ?: 0
                        val numerator = if (controls and 1 != 0) read(id, 1, 0, 2, true).second else -2L
                        val denominator = if ((controls shr 2) and 1 != 0) read(id, 2, 0, 2, true).second else -2L
                        event(UsbDiagnosticEvent.CLOCK_RATIO, id.toLong(), (numerator shl 32) or (denominator and 0xffffffffL))
                    }
                    id = source
                }
            }
            if (id != null && id in topology.clockSources && current()) {
                val controls = topology.clockControls[id] ?: 0
                event(UsbDiagnosticEvent.CLOCK_SOURCE, id.toLong(), controls.toLong())
                val rate = if (controls and 1 != 0) read(id, 1, 0, 4, true).second else -2L
                event(UsbDiagnosticEvent.CLOCK_READ, id.toLong(), rate)
                val valid = if ((controls shr 2) and 1 != 0) read(id, 2, 0, 1, true).second else -2L
                event(UsbDiagnosticEvent.CLOCK_VALIDITY, id.toLong(), valid)
            } else event(UsbDiagnosticEvent.CLOCK_SOURCE, -1, 0)
        } else if (current()) {
            val data = ByteArray(3)
            val result = transfer(0xA2, 0x81, 0x0100, alt.dataEndpoint, data, 3, 300)
            val rate = if (result == 3) (data[0].toLong() and 255) or ((data[1].toLong() and 255) shl 8) or ((data[2].toLong() and 255) shl 16) else -1
            event(UsbDiagnosticEvent.CLOCK_READ, alt.dataEndpoint.toLong(), rate)
        }
        if (!includeVolume || !current()) return
        val units = topology.featureUnits
        val unit = units.firstOrNull { it.sourceId == alt.terminalLink && (it.masterVolumeReadable || it.masterMuteReadable || it.channelVolumeReadable.isNotEmpty() || it.channelMuteReadable.isNotEmpty()) }
            ?: topology.volumeUnit(alt.terminalLink)
        if (unit == null) {
            event(UsbDiagnosticEvent.VOLUME_UNIT, -1, 0)
            return
        }
        event(UsbDiagnosticEvent.VOLUME_UNIT, unit.unitId.toLong(), unit.sourceId.toLong())
        val volumes = ((if (unit.masterVolumeReadable) listOf(0) else emptyList()) + unit.channelVolumeReadable).distinct()
        for (channel in volumes) {
            if (!current()) return
            val value = read(unit.unitId, 2, channel, 2, topology.version == 2)
            event(UsbDiagnosticEvent.VOLUME_READ, (unit.unitId.toLong() shl 32) or channel.toLong(), if (value.first == 2) value.second.toShort().toLong() else Long.MIN_VALUE)
        }
        val mutes = ((if (unit.masterMuteReadable) listOf(0) else emptyList()) + unit.channelMuteReadable).distinct()
        for (channel in mutes) {
            if (!current()) return
            val value = read(unit.unitId, 1, channel, 1, topology.version == 2)
            event(UsbDiagnosticEvent.MUTE_READ, (unit.unitId.toLong() shl 32) or channel.toLong(), value.second)
        }
        if (volumes.isEmpty()) event(UsbDiagnosticEvent.VOLUME_READ, unit.unitId.toLong() shl 32, Long.MIN_VALUE)
        if (mutes.isEmpty()) event(UsbDiagnosticEvent.MUTE_READ, unit.unitId.toLong() shl 32, -2)
    }
}
