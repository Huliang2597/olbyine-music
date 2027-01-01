package com.olbyine.music.playback.usb

/** DSD 怎么送给 DAC。 */
enum class UsbDsdMode(val label: String) {
    AUTO("自动"),
    DOP("DoP"),
    PCM("转 PCM"),
}

/** 一条 DSD 流选中的接口。[deviceRate] 是接口要设的采样率：原生 = DSD 率 / 32，DoP = DSD 率 / 16。 */
internal data class UsbDsdChoice(val alt: UacAlt, val deviceRate: Int, val native: Boolean) {
    val nativeMode: Int get() = if (native) UsbAudioNative.DSD_NATIVE else UsbAudioNative.DSD_DOP
    val label: String get() = if (native) "原生 DSD" else "DoP"
}

/**
 * 这台 DAC 能直接收哪些 DSD。接上时算一次，之后只读，播放线程随时可以问。
 * DAC 会不会解 DoP 在 USB 描述里看不出来，只能知道它收不收得下那个采样率的 24 位数据。
 */
internal class UsbDsdCaps(private val native: Map<Int, UacAlt>, private val dop: Map<Int, UacAlt>) {
    /** 打开失败过：这次连接里不再试，改走 PCM，免得一直没声音 */
    @Volatile var refused = false

    fun choose(dsdRate: Int, mode: UsbDsdMode): UsbDsdChoice? {
        if (refused || mode == UsbDsdMode.PCM) return null
        if (mode == UsbDsdMode.AUTO) native[dsdRate]?.let { return UsbDsdChoice(it, dsdRate / 32, true) }
        return dop[dsdRate]?.let { UsbDsdChoice(it, dsdRate / 16, false) }
    }

    fun describe(): String? {
        fun list(rates: Set<Int>) = rates.sorted().joinToString("/") { (it / 44_100).toString() }
        return listOfNotNull(
            native.keys.takeIf { it.isNotEmpty() }?.let { "原生 DSD${list(it)}" },
            dop.keys.takeIf { it.isNotEmpty() }?.let { "DoP DSD${list(it)}" },
        ).joinToString("；").ifEmpty { null }
    }

    companion object {
        /** DSD64 / 128 / 256 / 512 */
        val RATES = listOf(2_822_400, 5_644_800, 11_289_600, 22_579_200)

        /** 这些 DAC 切到原生 DSD 前要先发厂商自己的切换命令，这里不发命令，改用它们也支持的 DoP */
        private val needsVendorSwitch = setOf(
            0x0644 to 0x8043, 0x0644 to 0x8044, 0x0644 to 0x804A, 0x0644 to 0x806B, 0x0644 to 0x806C, 0x0644 to 0x807D,
            0x154E to 0x1002, 0x154E to 0x1003, 0x154E to 0x3005, 0x154E to 0x3006,
            0x1852 to 0x5062, 0x1852 to 0x5065, 0x3255 to 0x0000,
        )

        fun of(
            topology: UacTopology,
            vendorId: Int,
            productId: Int,
            supports: (UacAlt, Int) -> Boolean,
            fits: (UacAlt, Int) -> Boolean,
        ): UsbDsdCaps {
            fun pick(alts: List<UacAlt>, rate: Int) = alts.filter { it.channels == 2 && fits(it, rate) && supports(it, rate) }
                // 24 位的接口优先，32 位的也行（低 8 位补 0）
                .minByOrNull { it.bits }
            val nativeAlts = if ((vendorId to productId) in needsVendorSwitch) emptyList() else topology.dsdAlts
            val dopAlts = topology.alts.filter { it.bits >= 24 && it.subslot >= 3 }
            return UsbDsdCaps(
                native = RATES.mapNotNull { rate -> pick(nativeAlts, rate / 32)?.let { rate to it } }.toMap(),
                dop = RATES.mapNotNull { rate -> pick(dopAlts, rate / 16)?.let { rate to it } }.toMap(),
            )
        }
    }
}
