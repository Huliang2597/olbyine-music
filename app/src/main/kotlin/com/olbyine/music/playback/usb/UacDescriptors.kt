package com.olbyine.music.playback.usb

internal data class UacAlt(
    val interfaceNumber: Int,
    val alternateSetting: Int,
    val uacVersion: Int,
    val terminalLink: Int,
    val pcm: Boolean,
    val channels: Int,
    val subslot: Int,
    val bits: Int,
    val discreteRates: List<Int>,
    val continuousRates: IntRange?,
    val dataEndpoint: Int,
    val maxPacket: Int,
    val interval: Int,
    val syncType: Int,
    val feedbackEndpoint: Int,
    val feedbackMaxPacket: Int,
    val feedbackInterval: Int = 0,
    val dataUsage: Int = 0,
    val feedbackUsage: Int = -1,
    val synchronizationAddress: Int = 0,
    val implicitFeedbackEndpoint: Int = 0,
    val implicitFeedbackInterval: Int = 0,
    val implicitFeedbackMaxPacket: Int = 0,
    /** UAC2 的 RAW_DATA 接口：DAC 用它收原生 DSD（每帧每声道 32 个 DSD 位） */
    val raw: Boolean = false,
) {
    val frameBytes: Int get() = subslot * channels
}

internal data class UacFeatureUnit(
    val unitId: Int,
    val sourceId: Int,
    val masterVolume: Boolean,
    val masterMute: Boolean,
    val channelVolumes: List<Int>,
    val channelMutes: List<Int> = emptyList(),
    val masterMuteReadable: Boolean = masterMute,
    val masterVolumeReadable: Boolean = masterVolume,
    val channelMuteReadable: List<Int> = channelMutes,
    val channelVolumeReadable: List<Int> = channelVolumes,
)

internal data class UacTopology(
    val version: Int,
    val controlInterface: Int,
    val alts: List<UacAlt>,
    val terminalClock: Map<Int, Int>,
    val clockSources: Set<Int>,
    val clockSelectors: Map<Int, List<Int>>,
    val clockMultipliers: Map<Int, Int>,
    val featureUnits: List<UacFeatureUnit>,
    val clockControls: Map<Int, Int> = emptyMap(),
    val clockSelectorControls: Map<Int, Int> = emptyMap(),
    val clockMultiplierControls: Map<Int, Int> = emptyMap(),
    val dsdAlts: List<UacAlt> = emptyList(),
) {
    fun volumeUnit(terminal: Int): UacFeatureUnit? =
        featureUnits.firstOrNull { it.sourceId == terminal && (it.masterVolume || it.channelVolumes.isNotEmpty()) }
            ?: featureUnits.firstOrNull { it.masterVolume || it.channelVolumes.isNotEmpty() }
}

internal object UacDescriptors {
    private const val INTERFACE = 4
    private const val ENDPOINT = 5
    private const val CS_INTERFACE = 0x24
    private const val AUDIO = 1
    private const val AUDIO_CONTROL = 1
    private const val AUDIO_STREAMING = 2

    fun parse(raw: ByteArray): UacTopology? {
        var index = 0
        var interfaceNumber = -1
        var alternate = 0
        var interfaceClass = 0
        var interfaceSubclass = 0
        var controlInterface = -1
        var version = 1
        var current: AltBuilder? = null
        val alts = mutableListOf<UacAlt>()
        val terminalClock = HashMap<Int, Int>()
        val clockSources = HashSet<Int>()
        val clockSelectors = HashMap<Int, List<Int>>()
        val clockMultipliers = HashMap<Int, Int>()
        val clockControls = HashMap<Int, Int>()
        val clockSelectorControls = HashMap<Int, Int>()
        val clockMultiplierControls = HashMap<Int, Int>()
        val featureUnits = mutableListOf<UacFeatureUnit>()

        fun finishAlt() {
            current?.build()?.let(alts::add)
            current = null
        }

        while (index + 2 <= raw.size) {
            val length = raw[index].toInt() and 0xFF
            val type = raw[index + 1].toInt() and 0xFF
            if (length < 2 || index + length > raw.size) break
            val d = index
            val end = d + length
            fun u8(at: Int) = if (at in d until end) raw[at].toInt() and 0xFF else 0
            fun u16(at: Int) = u8(at) or (u8(at + 1) shl 8)
            fun u24(at: Int) = u16(at) or (u8(at + 2) shl 16)
            fun u32(at: Int) = u24(at) or (u8(at + 3) shl 24)
            when (type) {
                INTERFACE -> {
                    finishAlt()
                    interfaceClass = 0
                    interfaceSubclass = 0
                    if (length < 9) {
                        index += length
                        continue
                    }
                    interfaceNumber = u8(d + 2)
                    alternate = u8(d + 3)
                    interfaceClass = u8(d + 5)
                    interfaceSubclass = u8(d + 6)
                    val protocol = u8(d + 7)
                    if (interfaceClass == AUDIO && interfaceSubclass == AUDIO_CONTROL) {
                        controlInterface = interfaceNumber
                        version = if (protocol == 0x20) 2 else 1
                    }
                    if (interfaceClass == AUDIO && interfaceSubclass == AUDIO_STREAMING && alternate > 0) {
                        current = AltBuilder(interfaceNumber, alternate, if (protocol == 0x20) 2 else 1)
                    }
                }
                CS_INTERFACE -> if (length >= 3 && interfaceClass == AUDIO) {
                    val subtype = u8(d + 2)
                    if (interfaceSubclass == AUDIO_CONTROL) {
                        when (subtype) {
                            0x02 -> if (version == 2 && length >= 8) terminalClock[u8(d + 3)] = u8(d + 7)
                            0x06 -> featureUnits += parseFeatureUnit(raw, d, length, version)
                            0x0A -> if (version == 2 && length >= 8) {
                                val unitId = u8(d + 3)
                                clockSources += unitId
                                clockControls[unitId] = u8(d + 5)
                            }
                            0x0B -> if (version == 2 && length >= 7) {
                                val pins = u8(d + 4)
                                if (length >= 7 + pins) {
                                    val unitId = u8(d + 3)
                                    clockSelectors[unitId] = (0 until pins).map { u8(d + 5 + it) }
                                    clockSelectorControls[unitId] = u8(d + 5 + pins)
                                }
                            }
                            0x0C -> if (version == 2 && length >= 7) {
                                val unitId = u8(d + 3)
                                clockMultipliers[unitId] = u8(d + 4)
                                clockMultiplierControls[unitId] = u8(d + 5)
                            }
                        }
                    } else if (interfaceSubclass == AUDIO_STREAMING) {
                        val alt = current
                        if (alt != null) when (subtype) {
                            0x01 -> if (length < if (alt.version == 2) 16 else 7) {
                                alt.pcm = false
                            } else if (alt.version == 2) {
                                alt.terminalLink = u8(d + 3)
                                val formatType = u8(d + 5)
                                val formats = u32(d + 6)
                                alt.pcm = formatType == 1 && (formats and 1) != 0
                                // 最高位 = RAW_DATA
                                alt.raw = formatType == 1 && !alt.pcm && formats < 0
                                alt.channels = u8(d + 10)
                            } else {
                                alt.terminalLink = u8(d + 3)
                                alt.pcm = u16(d + 5) == 0x0001
                            }
                            0x02 -> if (length < if (alt.version == 2) 6 else 8) {
                                alt.pcm = false
                            } else if (u8(d + 3) == 1) {
                                if (alt.version == 2) {
                                    alt.subslot = u8(d + 4)
                                    alt.bits = u8(d + 5)
                                } else {
                                    alt.channels = u8(d + 4)
                                    alt.subslot = u8(d + 5)
                                    alt.bits = u8(d + 6)
                                    val count = u8(d + 7)
                                    if (length < 8 + (if (count == 0) 2 else count) * 3) {
                                        alt.pcm = false
                                    } else if (count == 0) {
                                        alt.continuous = u24(d + 8)..u24(d + 11)
                                    } else {
                                        alt.rates = (0 until count).map { u24(d + 8 + it * 3) }.filter { it > 0 }
                                    }
                                }
                            } else {
                                alt.pcm = false
                            }
                        }
                    }
                }
                ENDPOINT -> if (length >= 7) current?.let { alt ->
                    val address = u8(d + 2)
                    val attributes = u8(d + 3)
                    val packet = u16(d + 4)
                    val bytes = (packet and 0x7FF) * (1 + ((packet shr 11) and 0x3))
                    val interval = u8(d + 6)
                    val isochronous = attributes and 0x3 == 1
                    val usage = (attributes shr 4) and 0x3
                    if (isochronous && address and 0x80 == 0 && usage != 1) {
                        alt.dataEndpoint = address
                        alt.maxPacket = bytes
                        alt.interval = interval
                        alt.syncType = (attributes shr 2) and 0x3
                        alt.dataUsage = usage
                        alt.synchronizationAddress = if (length >= 9) u8(d + 8) else 0
                        if (alt.synchronizationAddress != 0) alt.feedbackEndpoint = alt.synchronizationAddress
                    } else if (isochronous && address and 0x80 != 0 && usage != 2) {
                        alt.feedbackEndpoint = address
                        alt.feedbackMaxPacket = bytes
                        alt.feedbackInterval = interval
                        alt.feedbackUsage = usage
                    } else if (isochronous && address and 0x80 != 0 && usage == 2) {
                        alt.implicitFeedbackEndpoint = address
                        alt.implicitFeedbackInterval = interval
                        alt.implicitFeedbackMaxPacket = bytes
                    }
                }
            }
            index += length
        }
        finishAlt()
        if (controlInterface < 0 || alts.isEmpty()) return null
        return UacTopology(
            version = version,
            controlInterface = controlInterface,
            alts = alts.filter { it.pcm && it.dataEndpoint != 0 && it.channels in 1..8 && it.subslot in 2..4 && it.bits in 16..32 },
            terminalClock = terminalClock,
            clockSources = clockSources,
            clockSelectors = clockSelectors,
            clockMultipliers = clockMultipliers,
            featureUnits = featureUnits,
            clockControls = clockControls,
            clockSelectorControls = clockSelectorControls,
            clockMultiplierControls = clockMultiplierControls,
            dsdAlts = alts.filter { it.raw && it.dataEndpoint != 0 && it.channels in 1..8 && it.subslot == 4 },
        )
    }

    private fun parseFeatureUnit(raw: ByteArray, d: Int, length: Int, version: Int): List<UacFeatureUnit> {
        if (version == 2) {
            if (length < 10 || (length - 6) % 4 != 0) return emptyList()
        } else if (length < 8) {
            return emptyList()
        }
        fun u8(at: Int) = raw[at].toInt() and 0xFF
        val unitId = u8(d + 3)
        val sourceId = u8(d + 4)
        return if (version == 2) {
            val count = (length - 6) / 4
            fun controls(channel: Int) = u8(d + 5 + channel * 4)
            val master = controls(0)
            listOf(
                UacFeatureUnit(
                    unitId = unitId,
                    sourceId = sourceId,
                    masterVolume = (master shr 2) and 0x3 == 0x3,
                    masterMute = master and 0x3 == 0x3,
                    channelVolumes = (1 until count).filter { (controls(it) shr 2) and 0x3 == 0x3 },
                    channelMutes = (1 until count).filter { controls(it) and 0x3 == 0x3 },
                    masterMuteReadable = master and 0x1 != 0,
                    masterVolumeReadable = (master shr 2) and 0x1 != 0,
                    channelMuteReadable = (1 until count).filter { controls(it) and 0x1 != 0 },
                    channelVolumeReadable = (1 until count).filter { (controls(it) shr 2) and 0x1 != 0 },
                ),
            )
        } else {
            val size = u8(d + 5)
            if (size == 0 || length < 7 + size || (length - 7) % size != 0) return emptyList()
            val count = (length - 7) / size
            fun controls(channel: Int) = u8(d + 6 + channel * size)
            val master = controls(0)
            listOf(
                UacFeatureUnit(
                    unitId = unitId,
                    sourceId = sourceId,
                    masterVolume = master and 0x2 != 0,
                    masterMute = master and 0x1 != 0,
                    channelVolumes = (1 until count).filter { controls(it) and 0x2 != 0 },
                    channelMutes = (1 until count).filter { controls(it) and 0x1 != 0 },
                ),
            )
        }
    }

    private class AltBuilder(val interfaceNumber: Int, val alternate: Int, val version: Int) {
        var terminalLink = 0
        var pcm = true
        var raw = false
        var channels = 0
        var subslot = 0
        var bits = 0
        var rates: List<Int> = emptyList()
        var continuous: IntRange? = null
        var dataEndpoint = 0
        var maxPacket = 0
        var interval = 1
        var syncType = 0
        var feedbackEndpoint = 0
        var feedbackMaxPacket = 0
        var feedbackInterval = 0
        var dataUsage = 0
        var feedbackUsage = -1
        var synchronizationAddress = 0
        var implicitFeedbackEndpoint = 0
        var implicitFeedbackInterval = 0
        var implicitFeedbackMaxPacket = 0

        fun build() = UacAlt(
            interfaceNumber = interfaceNumber,
            alternateSetting = alternate,
            uacVersion = version,
            terminalLink = terminalLink,
            pcm = pcm,
            channels = channels,
            subslot = subslot,
            bits = bits,
            discreteRates = rates,
            continuousRates = continuous,
            dataEndpoint = dataEndpoint,
            maxPacket = maxPacket,
            interval = interval,
            syncType = syncType,
            feedbackEndpoint = feedbackEndpoint,
            feedbackMaxPacket = feedbackMaxPacket,
            feedbackInterval = feedbackInterval,
            dataUsage = dataUsage,
            feedbackUsage = feedbackUsage,
            synchronizationAddress = synchronizationAddress,
            implicitFeedbackEndpoint = implicitFeedbackEndpoint,
            implicitFeedbackInterval = implicitFeedbackInterval,
            implicitFeedbackMaxPacket = implicitFeedbackMaxPacket,
            raw = raw,
        )
    }
}
