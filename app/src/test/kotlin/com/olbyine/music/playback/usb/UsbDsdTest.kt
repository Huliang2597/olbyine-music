package com.olbyine.music.playback.usb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbDsdTest {
    private fun d(vararg values: Int) = byteArrayOf((values.size + 1).toByte()) + ByteArray(values.size) { values[it].toByte() }

    private fun streaming(alt: Int, formats: Long, subslot: Int, bits: Int, maxPacket: Int = 1_024): ByteArray {
        val f = (0..3).map { ((formats ushr (it * 8)) and 0xFF).toInt() }
        return d(4, 1, alt, 1, 1, 2, 0x20, 0) +
            d(0x24, 0x01, 1, 0, 1, f[0], f[1], f[2], f[3], 2, 3, 0, 0, 0, 0) +
            d(0x24, 0x02, 1, subslot, bits) +
            d(5, 0x01, 0x05, maxPacket and 0xFF, maxPacket shr 8, 1)
    }

    private fun topology(vararg alts: ByteArray): UacTopology {
        val control = d(4, 0, 0, 0, 1, 1, 0x20, 0) + d(0x24, 0x01, 0, 2, 0, 0, 0, 0)
        val raw = d(1, 0, 2, 0xEF, 2, 1, 64, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1) + d(2, 0, 0, 2, 1, 0, 0x80, 50) + control + alts.fold(ByteArray(0)) { a, b -> a + b }
        return requireNotNull(UacDescriptors.parse(raw))
    }

    private val pcm32 = streaming(1, 0x0000_0001, 4, 32)
    private val raw32 = streaming(3, 0x8000_0000, 4, 32)

    private fun caps(topology: UacTopology, top: Int = 768_000, vid: Int = 0x20B1, pid: Int = 1) =
        UsbDsdCaps.of(topology, vid, pid, supports = { _, rate -> rate <= top }, fits = { _, _ -> true })

    @Test
    fun rawDataInterfaceIsKeptApartFromPcm() {
        val topology = topology(pcm32, raw32)
        assertEquals(listOf(1), topology.alts.map { it.alternateSetting })
        assertEquals(listOf(3), topology.dsdAlts.map { it.alternateSetting })
        assertTrue(topology.dsdAlts.single().raw)
        assertFalse(topology.alts.single().raw)
    }

    @Test
    fun nativeDsdComesFirstAndRunsAtOneThirtySecondOfTheDsdRate() {
        val caps = caps(topology(pcm32, raw32))
        for ((rate, device) in listOf(2_822_400 to 88_200, 5_644_800 to 176_400, 11_289_600 to 352_800, 22_579_200 to 705_600)) {
            val choice = requireNotNull(caps.choose(rate, UsbDsdMode.AUTO))
            assertTrue(choice.native)
            assertEquals(device, choice.deviceRate)
            assertEquals(3, choice.alt.alternateSetting)
        }
        assertEquals("原生 DSD64/128/256/512；DoP DSD64/128/256", caps.describe())
    }

    @Test
    fun dopIsUsedWhenThereIsNoNativeInterfaceOrItIsChosen() {
        val noRaw = requireNotNull(caps(topology(pcm32)).choose(2_822_400, UsbDsdMode.AUTO))
        assertFalse(noRaw.native)
        assertEquals(176_400, noRaw.deviceRate)
        val forced = requireNotNull(caps(topology(pcm32, raw32)).choose(5_644_800, UsbDsdMode.DOP))
        assertFalse(forced.native)
        assertEquals(352_800, forced.deviceRate)
    }

    @Test
    fun unsupportedRatesModesAndRefusalsLeadToPcm() {
        val caps = caps(topology(pcm32), top = 192_000)
        assertNull("DSD128 的 DoP 要 352.8 kHz", caps.choose(5_644_800, UsbDsdMode.AUTO))
        assertNull(caps.choose(2_822_400, UsbDsdMode.PCM))
        assertEquals(176_400, caps.choose(2_822_400, UsbDsdMode.AUTO)?.deviceRate)
        caps.refused = true
        assertNull(caps.choose(2_822_400, UsbDsdMode.AUTO))
        assertNull("16 位接口装不下 DoP", caps(topology(streaming(1, 1, 2, 16))).choose(2_822_400, UsbDsdMode.AUTO))
    }

    @Test
    fun devicesNeedingAVendorCommandUseDop() {
        val choice = requireNotNull(caps(topology(pcm32, raw32), vid = 0x0644, pid = 0x8043).choose(2_822_400, UsbDsdMode.AUTO))
        assertFalse(choice.native)
    }
}
