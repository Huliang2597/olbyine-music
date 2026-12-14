package com.olbyine.music.playback

import androidx.media3.common.Player

internal object ListenTogetherSessionPolicy {
    const val INTERNAL_CONTROLLER_HINT = "com.olbyine.music.INTERNAL_PLAYBACK_CONTROLLER"

    fun isInternalController(samePackage: Boolean, sameUid: Boolean, marked: Boolean, notification: Boolean): Boolean =
        samePackage && sameUid && marked && !notification

    fun blocksCommand(inRoom: Boolean, internalController: Boolean, command: Int): Boolean =
        inRoom && !internalController && command in navigationCommands

    fun availableCommands(commands: Player.Commands, inRoom: Boolean, internalController: Boolean): Player.Commands =
        if (!inRoom || internalController) commands else commands.buildUpon().removeAll(*navigationCommands).build()

    private val navigationCommands = intArrayOf(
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
}
