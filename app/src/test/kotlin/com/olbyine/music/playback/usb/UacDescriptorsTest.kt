package com.olbyine.music.playback.usb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UacDescriptorsTest {
    @Test
    fun truncatedRateListCannotReadTheFollowingEndpointDescriptor() {
        val topology = parse(
            controlInterface(1),
            streamingInterface(1),
            streamingGeneral(1),
            descriptor(0x24, 0x02, 1, 2, 3, 24, 1),
            endpoint(0x01, 0x05, 192, 1),
        )

        assertTrue(topology.alts.isEmpty())
    }

    @Test
    fun explicitFeedbackIncludesIntervalUsageAndSynchronizationAddress() {
        val alt = playback(
            1,
            descriptor(5, 0x01, 0x05, 0x40, 0x11, 4, 0, 0x82),
            endpoint(0x82, 0x11, 4, 7),
        ).alts.single()

        assertEquals(0x01, alt.dataEndpoint)
        assertEquals(960, alt.maxPacket)
        assertEquals(4, alt.interval)
        assertEquals(1, alt.syncType)
        assertEquals(0, alt.dataUsage)
        assertEquals(0x82, alt.synchronizationAddress)
        assertEquals(0x82, alt.feedbackEndpoint)
        assertEquals(4, alt.feedbackMaxPacket)
        assertEquals(7, alt.feedbackInterval)
        assertEquals(1, alt.feedbackUsage)
    }

    @Test
    fun implicitFeedbackRemainsDiagnosticOnly() {
        val alt = playback(
            2,
            endpoint(0x01, 0x25, 288, 2),
            endpoint(0x83, 0x21, 0x0A00, 5),
        ).alts.single()

        assertEquals(0x01, alt.dataEndpoint)
        assertEquals(2, alt.dataUsage)
        assertEquals(0, alt.feedbackEndpoint)
        assertEquals(0, alt.feedbackMaxPacket)
        assertEquals(0, alt.feedbackInterval)
        assertEquals(-1, alt.feedbackUsage)
        assertEquals(0, alt.synchronizationAddress)
        assertEquals(0x83, alt.implicitFeedbackEndpoint)
        assertEquals(5, alt.implicitFeedbackInterval)
        assertEquals(1024, alt.implicitFeedbackMaxPacket)
    }

    @Test
    fun explicitFeedbackRetainsTheOldSelectionWhenImplicitFeedbackIsPresent() {
        for (feedbackFirst in listOf(false, true)) {
            val feedback = endpoint(0x82, 0x11, 4, 6)
            val implicit = endpoint(0x83, 0x21, 96, 3)
            val endpoints = if (feedbackFirst) arrayOf(feedback, implicit) else arrayOf(implicit, feedback)
            val alt = playback(2, endpoint(0x01, 0x05, 288, 1), *endpoints).alts.single()

            assertEquals(0x82, alt.feedbackEndpoint)
            assertEquals(4, alt.feedbackMaxPacket)
            assertEquals(6, alt.feedbackInterval)
            assertEquals(1, alt.feedbackUsage)
            assertEquals(0x83, alt.implicitFeedbackEndpoint)
        }
    }

    @Test
    fun nonFeedbackUsageInEndpointStillFollowsTheOldSelection() {
        val alt = playback(
            2,
            endpoint(0x01, 0x05, 288, 1),
            endpoint(0x82, 0x11, 4, 6),
            endpoint(0x84, 0x01, 8, 9),
        ).alts.single()

        assertEquals(0x84, alt.feedbackEndpoint)
        assertEquals(8, alt.feedbackMaxPacket)
        assertEquals(9, alt.feedbackInterval)
        assertEquals(0, alt.feedbackUsage)
    }

    @Test
    fun synchronizationAddressAloneRetainsUnknownFeedbackMetadata() {
        val alt = playback(1, descriptor(5, 0x01, 0x05, 0x20, 0x01, 1, 0, 0x85)).alts.single()

        assertEquals(0x85, alt.feedbackEndpoint)
        assertEquals(0x85, alt.synchronizationAddress)
        assertEquals(0, alt.feedbackMaxPacket)
        assertEquals(0, alt.feedbackInterval)
        assertEquals(-1, alt.feedbackUsage)
    }

    @Test
    fun diagnosticEndpointMetadataDoesNotLeakAcrossAlternates() {
        val topology = parse(
            controlInterface(2),
            streamingInterface(2),
            streamingGeneral(2),
            format(2),
            endpoint(0x01, 0x25, 288, 1),
            endpoint(0x82, 0x11, 4, 6),
            endpoint(0x83, 0x21, 96, 3),
            streamingInterface(2, 2),
            streamingGeneral(2),
            format(2),
            endpoint(0x02, 0x05, 192, 1),
        )
        val alt = topology.alts.last()

        assertEquals(2, topology.alts.size)
        assertEquals(0, alt.dataUsage)
        assertEquals(0, alt.feedbackEndpoint)
        assertEquals(0, alt.feedbackInterval)
        assertEquals(-1, alt.feedbackUsage)
        assertEquals(0, alt.implicitFeedbackEndpoint)
        assertEquals(0, alt.implicitFeedbackInterval)
        assertEquals(0, alt.implicitFeedbackMaxPacket)
    }

    @Test
    fun clockControlsArePreservedAlongsideExistingClockMappings() {
        val topology = withControls(
            2,
            descriptor(0x24, 0x0A, 0x10, 0x03, 0x05, 0, 0),
            descriptor(0x24, 0x0A, 0x11, 0x01, 0x0F, 0, 0),
            descriptor(0x24, 0x0B, 0x12, 2, 0x10, 0x11, 0x03, 0),
            descriptor(0x24, 0x0C, 0x13, 0x12, 0x0D, 0),
            descriptor(0x24, 0x02, 1, 1, 1, 0, 0x13, 2, 3, 0, 0, 0, 0, 0, 0, 0),
        )

        assertEquals(setOf(0x10, 0x11), topology.clockSources)
        assertEquals(mapOf(0x10 to 0x05, 0x11 to 0x0F), topology.clockControls)
        assertEquals(mapOf(0x12 to listOf(0x10, 0x11)), topology.clockSelectors)
        assertEquals(mapOf(0x12 to 0x03), topology.clockSelectorControls)
        assertEquals(mapOf(0x13 to 0x12), topology.clockMultipliers)
        assertEquals(mapOf(0x13 to 0x0D), topology.clockMultiplierControls)
        assertEquals(mapOf(1 to 0x13), topology.terminalClock)
    }

    @Test
    fun uac1DoesNotInterpretClockSubtypesAsUac2Controls() {
        val topology = withControls(
            1,
            descriptor(0x24, 0x0A, 0x10, 0x03, 0x05, 0, 0),
            descriptor(0x24, 0x0B, 0x12, 1, 0x10, 0x03, 0),
            descriptor(0x24, 0x0C, 0x13, 0x12, 0x0D, 0),
        )

        assertTrue(topology.clockSources.isEmpty())
        assertTrue(topology.clockControls.isEmpty())
        assertTrue(topology.clockSelectors.isEmpty())
        assertTrue(topology.clockSelectorControls.isEmpty())
        assertTrue(topology.clockMultipliers.isEmpty())
        assertTrue(topology.clockMultiplierControls.isEmpty())
    }

    @Test
    fun uac2FeatureControlsDistinguishReadableWritableAndReservedValues() {
        val unit = withControls(2, uac2Feature(0x20, 1, 0x05, 0x0F, 0x0A, 0x01, 0x04, 0x00)).featureUnits.single()

        assertEquals(false, unit.masterMute)
        assertEquals(false, unit.masterVolume)
        assertTrue(unit.masterMuteReadable)
        assertTrue(unit.masterVolumeReadable)
        assertEquals(listOf(1), unit.channelMutes)
        assertEquals(listOf(1), unit.channelVolumes)
        assertEquals(listOf(1, 3), unit.channelMuteReadable)
        assertEquals(listOf(1, 4), unit.channelVolumeReadable)
    }

    @Test
    fun uac2ReadOnlyFeatureDoesNotChangeWritableVolumeUnitSelection() {
        val topology = withControls(
            2,
            uac2Feature(0x20, 1, 0x05),
            uac2Feature(0x21, 9, 0x0F),
        )
        val writable = topology.featureUnits.last()

        assertTrue(writable.masterMute)
        assertTrue(writable.masterVolume)
        assertTrue(writable.masterMuteReadable)
        assertTrue(writable.masterVolumeReadable)
        assertEquals(0x21, topology.volumeUnit(1)?.unitId)
    }

    @Test
    fun uac1FeatureControlsRemainReadableAndWritable() {
        val unit = withControls(
            1,
            descriptor(0x24, 0x06, 0x20, 1, 1, 3, 1, 2, 0, 0),
        ).featureUnits.single()

        assertTrue(unit.masterMute)
        assertTrue(unit.masterVolume)
        assertTrue(unit.masterMuteReadable)
        assertTrue(unit.masterVolumeReadable)
        assertEquals(listOf(1), unit.channelMutes)
        assertEquals(listOf(2), unit.channelVolumes)
        assertEquals(unit.channelMutes, unit.channelMuteReadable)
        assertEquals(unit.channelVolumes, unit.channelVolumeReadable)
    }

    @Test
    fun uac1HighControlBytesCannotAliasMuteOrVolumeBits() {
        val unit = withControls(
            1,
            descriptor(0x24, 0x06, 0x20, 1, 5, 0, 0, 0, 0, 3, 0),
        ).featureUnits.single()

        assertEquals(false, unit.masterMute)
        assertEquals(false, unit.masterVolume)
        assertEquals(false, unit.masterMuteReadable)
        assertEquals(false, unit.masterVolumeReadable)
    }

    @Test
    fun incompleteFeatureControlArraysAreRejected() {
        val malformed = listOf(
            2 to descriptor(0x24, 0x06),
            2 to descriptor(0x24, 0x06, 0x20, 1, 0),
            2 to descriptor(0x24, 0x06, 0x20, 1, 0x0F, 0, 0, 0, 0x7F, 0),
            1 to descriptor(0x24, 0x06, 0x20, 1, 0, 3, 0),
            1 to descriptor(0x24, 0x06, 0x20, 1, 2, 3, 0, 0x7F, 0),
        )
        for ((version, unit) in malformed) {
            val topology = withControls(version, unit)

            assertTrue("version=$version bytes=${unit.toList()}", topology.featureUnits.isEmpty())
        }
    }

    @Test
    fun shortEndpointsCannotReplacePreviouslySelectedEndpoints() {
        for (address in listOf(0x02, 0x84, 0x85)) {
            val attributes = when (address) {
                0x02 -> 0x05
                0x84 -> 0x11
                else -> 0x21
            }
            for (length in 2..6) {
                val short = endpoint(address, attributes, 8, 9).copyOf(length)
                short[0] = length.toByte()
                val alt = playback(
                    2,
                    endpoint(0x01, 0x05, 288, 1),
                    endpoint(0x82, 0x11, 4, 6),
                    endpoint(0x83, 0x21, 96, 3),
                    short,
                    descriptor(0),
                ).alts.single()

                assertEquals("address=$address length=$length", 0x01, alt.dataEndpoint)
                assertEquals(288, alt.maxPacket)
                assertEquals(1, alt.interval)
                assertEquals(0x82, alt.feedbackEndpoint)
                assertEquals(4, alt.feedbackMaxPacket)
                assertEquals(6, alt.feedbackInterval)
                assertEquals(0x83, alt.implicitFeedbackEndpoint)
                assertEquals(96, alt.implicitFeedbackMaxPacket)
                assertEquals(3, alt.implicitFeedbackInterval)
            }
        }
    }

    @Test
    fun shortClassSpecificDescriptorCannotBorrowTheNextLengthAsItsSubtype() {
        val topology = playback(
            2,
            endpoint(0x01, 0x05, 288, 1),
            descriptor(0x24),
            descriptor(0),
        )

        assertEquals(1, topology.alts.size)
    }

    @Test
    fun shortInterfaceCannotBorrowAudioControlFieldsFromTheNextDescriptor() {
        val topology = parse(
            controlInterface(2),
            streamingInterface(2),
            streamingGeneral(2),
            format(2),
            endpoint(0x01, 0x05, 288, 1),
            descriptor(4),
            descriptor(0, 0, 1, 1, 0x20, 0, 0, 0),
            uac2Feature(0x20, 1, 0x0F),
        )

        assertEquals(0, topology.controlInterface)
        assertTrue(topology.featureUnits.isEmpty())
        assertEquals(1, topology.alts.size)
    }

    @Test
    fun truncatedStreamingGeneralCannotReuseAnEarlierValidFormat() {
        for (version in 1..2) {
            val general = streamingGeneral(version)
            for (length in 3 until general.size) {
                val short = general.copyOf(length)
                short[0] = length.toByte()
                val topology = playback(
                    version,
                    endpoint(0x01, 0x05, 288, 1),
                    short,
                    endpoint(0x01, 0x00, 288, 1),
                )

                assertTrue("version=$version length=$length", topology.alts.isEmpty())
            }
        }
    }

    @Test
    fun truncatedTypeIFormatCannotBorrowBitResolutionFromTheNextDescriptor() {
        val topology = playback(
            2,
            endpoint(0x01, 0x05, 288, 1),
            descriptor(0x24, 0x02, 1, 3),
            byteArrayOf(24, 0) + ByteArray(22),
        )

        assertTrue(topology.alts.isEmpty())
    }

    @Test
    fun clockDescriptorsRequireCompleteControlsAndSourceArrays() {
        val clocks = listOf(
            descriptor(0x24, 0x0A, 0x10, 0x03, 0x05, 0, 0),
            descriptor(0x24, 0x0B, 0x12, 2, 0x10, 0x11, 0x03, 0),
            descriptor(0x24, 0x0C, 0x13, 0x12, 0x0D, 0),
        )
        for (clock in clocks) {
            for (length in 3 until clock.size) {
                val short = clock.copyOf(length)
                short[0] = length.toByte()
                val topology = withControls(2, short, descriptor(0))

                assertTrue(topology.clockSources.isEmpty())
                assertTrue(topology.clockControls.isEmpty())
                assertTrue(topology.clockSelectors.isEmpty())
                assertTrue(topology.clockSelectorControls.isEmpty())
                assertTrue(topology.clockMultipliers.isEmpty())
                assertTrue(topology.clockMultiplierControls.isEmpty())
            }
        }
    }

    @Test
    fun implicitFeedbackWithSynchronizationAddressKeepsLegacyEndpointSelection() {
        val alt = playback(
            1,
            descriptor(5, 0x01, 0x05, 0x20, 0x01, 1, 0, 0x83),
            endpoint(0x83, 0x21, 96, 3),
        ).alts.single()

        assertEquals(0x83, alt.feedbackEndpoint)
        assertEquals(0, alt.feedbackMaxPacket)
        assertEquals(0, alt.feedbackInterval)
        assertEquals(-1, alt.feedbackUsage)
        assertEquals(0x83, alt.synchronizationAddress)
        assertEquals(0x83, alt.implicitFeedbackEndpoint)
        assertEquals(96, alt.implicitFeedbackMaxPacket)
        assertEquals(3, alt.implicitFeedbackInterval)
    }

    @Test
    fun outFeedbackUsageAndNonIsochronousEndpointsRemainIgnored() {
        val alt = playback(
            2,
            endpoint(0x01, 0x05, 288, 1),
            endpoint(0x02, 0x11, 4, 2),
            endpoint(0x83, 0x12, 8, 3),
            endpoint(0x84, 0x22, 96, 4),
        ).alts.single()

        assertEquals(0x01, alt.dataEndpoint)
        assertEquals(288, alt.maxPacket)
        assertEquals(0, alt.feedbackEndpoint)
        assertEquals(0, alt.implicitFeedbackEndpoint)
    }

    @Test
    fun uac1DiscreteRatesRetainLittleEndianValuesAndDropZeroEntries() {
        val topology = parse(
            controlInterface(1),
            streamingInterface(1),
            streamingGeneral(1),
            descriptor(0x24, 0x02, 1, 2, 3, 24, 3, 0x44, 0xAC, 0, 0, 0, 0, 0, 0xEE, 2),
            endpoint(0x01, 0x05, 288, 1),
        )
        val alt = topology.alts.single()

        assertEquals(listOf(44100, 192000), alt.discreteRates)
        assertEquals(null, alt.continuousRates)
        assertEquals(2, alt.channels)
        assertEquals(3, alt.subslot)
        assertEquals(24, alt.bits)
        assertEquals(6, alt.frameBytes)
    }

    @Test
    fun uac1ContinuousRatesRetainBothBounds() {
        val topology = parse(
            controlInterface(1),
            streamingInterface(1),
            streamingGeneral(1),
            descriptor(0x24, 0x02, 1, 2, 3, 24, 0, 0x44, 0xAC, 0, 0, 0xEE, 2),
            endpoint(0x01, 0x05, 288, 1),
        )
        val alt = topology.alts.single()

        assertTrue(alt.discreteRates.isEmpty())
        assertEquals(44100..192000, alt.continuousRates)
    }

    @Test
    fun truncatedVariableRatePayloadsAreRejectedAtEveryBoundary() {
        for (count in listOf(0, 2)) {
            val complete = descriptor(0x24, 0x02, 1, 2, 3, 24, count, 0x44, 0xAC, 0, 0, 0xEE, 2)
            for (length in 8 until complete.size) {
                val short = complete.copyOf(length)
                short[0] = length.toByte()
                val topology = parse(
                    controlInterface(1),
                    streamingInterface(1),
                    streamingGeneral(1),
                    short,
                    endpoint(0x01, 0x05, 288, 1),
                )

                assertTrue("count=$count length=$length", topology.alts.isEmpty())
            }
        }
    }

    @Test
    fun invalidDescriptorLengthsStopAtTheLastCompleteAlternate() {
        for (suffix in listOf(byteArrayOf(0, 5), byteArrayOf(1, 5), byteArrayOf(9, 5, 1), byteArrayOf(9))) {
            val topology = playback(2, endpoint(0x01, 0x05, 288, 1), suffix)

            assertEquals(1, topology.alts.size)
            assertEquals(0x01, topology.alts.single().dataEndpoint)
        }
    }

    @Test
    fun uac2ControlPermissionsAreIndependentForEveryTwoBitCombination() {
        for (mute in 0..3) {
            for (volume in 0..3) {
                val controls = mute or (volume shl 2)
                val unit = withControls(2, uac2Feature(0x20, 1, controls, controls)).featureUnits.single()

                assertEquals(mute == 3, unit.masterMute)
                assertEquals(volume == 3, unit.masterVolume)
                assertEquals(mute == 1 || mute == 3, unit.masterMuteReadable)
                assertEquals(volume == 1 || volume == 3, unit.masterVolumeReadable)
                assertEquals(if (mute == 3) listOf(1) else emptyList<Int>(), unit.channelMutes)
                assertEquals(if (volume == 3) listOf(1) else emptyList<Int>(), unit.channelVolumes)
                assertEquals(if (mute == 1 || mute == 3) listOf(1) else emptyList<Int>(), unit.channelMuteReadable)
                assertEquals(if (volume == 1 || volume == 3) listOf(1) else emptyList<Int>(), unit.channelVolumeReadable)
            }
        }
    }

    @Test
    fun uac1MultiByteControlStrideRetainsOneBasedChannelNumbers() {
        val unit = withControls(
            1,
            descriptor(0x24, 0x06, 0x20, 1, 2, 3, 0xFF, 1, 0xFF, 2, 0xFF, 0),
        ).featureUnits.single()

        assertEquals(0x20, unit.unitId)
        assertEquals(1, unit.sourceId)
        assertTrue(unit.masterMute)
        assertTrue(unit.masterVolume)
        assertEquals(listOf(1), unit.channelMutes)
        assertEquals(listOf(2), unit.channelVolumes)
        assertEquals(listOf(1), unit.channelMuteReadable)
        assertEquals(listOf(2), unit.channelVolumeReadable)
    }

    @Test
    fun addedMetadataDefaultsPreserveExistingConstructors() {
        val alt = UacAlt(1, 1, 1, 1, true, 2, 3, 24, listOf(48000), null, 1, 288, 1, 1, 0, 0)
        val unit = UacFeatureUnit(0x20, 1, true, true, listOf(1, 2))
        val topology = UacTopology(1, 0, listOf(alt), emptyMap(), emptySet(), emptyMap(), emptyMap(), listOf(unit))

        assertEquals(0, alt.feedbackInterval)
        assertEquals(0, alt.dataUsage)
        assertEquals(-1, alt.feedbackUsage)
        assertEquals(0, alt.synchronizationAddress)
        assertEquals(0, alt.implicitFeedbackEndpoint)
        assertEquals(0, alt.implicitFeedbackInterval)
        assertEquals(0, alt.implicitFeedbackMaxPacket)
        assertTrue(topology.clockControls.isEmpty())
        assertTrue(topology.clockSelectorControls.isEmpty())
        assertTrue(topology.clockMultiplierControls.isEmpty())
        assertTrue(unit.channelMutes.isEmpty())
        assertEquals(unit.masterMute, unit.masterMuteReadable)
        assertEquals(unit.masterVolume, unit.masterVolumeReadable)
        assertEquals(unit.channelMutes, unit.channelMuteReadable)
        assertEquals(unit.channelVolumes, unit.channelVolumeReadable)
    }

    private fun uac2Feature(unitId: Int, sourceId: Int, vararg controls: Int): ByteArray {
        val bytes = controls.flatMap { control -> (0..3).map { (control ushr (it * 8)) and 0xFF } }
        return descriptor(0x24, 0x06, unitId, sourceId, *bytes.toIntArray(), 0)
    }

    private fun withControls(version: Int, vararg controls: ByteArray) = parse(
        controlInterface(version),
        *controls,
        streamingInterface(version),
        streamingGeneral(version),
        format(version),
        endpoint(0x01, 0x05, 288, 1),
    )

    private fun playback(version: Int, vararg endpoints: ByteArray) = parse(
        controlInterface(version),
        streamingInterface(version),
        streamingGeneral(version),
        format(version),
        *endpoints,
    )

    private fun parse(vararg descriptors: ByteArray): UacTopology {
        val topology = UacDescriptors.parse(descriptors.fold(byteArrayOf()) { raw, descriptor -> raw + descriptor })
        assertNotNull(topology)
        return topology!!
    }

    private fun controlInterface(version: Int) =
        descriptor(4, 0, 0, 0, 1, 1, if (version == 2) 0x20 else 0, 0)

    private fun streamingInterface(version: Int, alternate: Int = 1) =
        descriptor(4, 1, alternate, 2, 1, 2, if (version == 2) 0x20 else 0, 0)

    private fun streamingGeneral(version: Int) = if (version == 2) {
        descriptor(0x24, 0x01, 1, 0, 1, 1, 0, 0, 0, 2, 3, 0, 0, 0, 0)
    } else {
        descriptor(0x24, 0x01, 1, 0, 1, 0)
    }

    private fun format(version: Int) = if (version == 2) {
        descriptor(0x24, 0x02, 1, 3, 24)
    } else {
        descriptor(0x24, 0x02, 1, 2, 3, 24, 1, 0x80, 0xBB, 0)
    }

    private fun endpoint(address: Int, attributes: Int, packet: Int, interval: Int) =
        descriptor(5, address, attributes, packet and 0xFF, packet shr 8, interval)

    private fun descriptor(vararg bytes: Int) =
        byteArrayOf((bytes.size + 1).toByte()) + bytes.map(Int::toByte).toByteArray()
}
