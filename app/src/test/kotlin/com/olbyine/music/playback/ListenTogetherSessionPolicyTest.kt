package com.olbyine.music.playback

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenTogetherSessionPolicyTest {
    private val navigation = listOf(
        Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
        Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
        Player.COMMAND_SEEK_BACK,
        Player.COMMAND_SEEK_FORWARD,
        Player.COMMAND_SEEK_TO_PREVIOUS,
        Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
        Player.COMMAND_SEEK_TO_NEXT,
        Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
        Player.COMMAND_SEEK_TO_MEDIA_ITEM,
    )

    @Test fun roomBlocksEveryExternalNavigationCommand() {
        navigation.forEach { assertTrue("command=$it", ListenTogetherSessionPolicy.blocksCommand(true, false, it)) }
    }

    @Test fun internalSyncKeepsEveryNavigationCommand() {
        navigation.forEach { assertFalse(ListenTogetherSessionPolicy.blocksCommand(true, true, it)) }
    }

    @Test fun leavingRestoresEveryExternalNavigationCommand() {
        navigation.forEach { assertFalse(ListenTogetherSessionPolicy.blocksCommand(false, false, it)) }
    }

    @Test fun roomPreservesPlayPauseAndVolume() {
        listOf(Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_SET_VOLUME,
            Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS, Player.COMMAND_CHANGE_MEDIA_ITEMS).forEach {
            assertFalse(ListenTogetherSessionPolicy.blocksCommand(true, false, it))
        }
    }

    @Test fun packageAndMarkerAreBothRequired() {
        assertTrue(ListenTogetherSessionPolicy.isInternalController(true, true, true, false))
        assertFalse(ListenTogetherSessionPolicy.isInternalController(true, true, false, false))
        assertFalse(ListenTogetherSessionPolicy.isInternalController(false, true, true, false))
        assertFalse(ListenTogetherSessionPolicy.isInternalController(true, false, true, false))
    }

    @Test fun notificationControllerNeverGetsInternalPrivileges() {
        assertFalse(ListenTogetherSessionPolicy.isInternalController(true, true, true, true))
    }
}
