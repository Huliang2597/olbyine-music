package com.olbyine.music.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class SheetContentScrollConnectionTest {
    @Test
    fun consumesDownwardRemainderAfterListReachesTop() {
        assertEquals(Offset(0f, 160f), SheetContentScrollConnection.onPostScroll(Offset(0f, 60f), Offset(0f, 160f), NestedScrollSource.UserInput))
    }

    @Test
    fun leavesUpwardMotionAvailableToTheExistingSheet() {
        assertEquals(Offset.Zero, SheetContentScrollConnection.onPostScroll(Offset.Zero, Offset(0f, -60f), NestedScrollSource.UserInput))
    }

    @Test
    fun doesNotConsumeHorizontalRemainder() {
        assertEquals(Offset(0f, 30f), SheetContentScrollConnection.onPostScroll(Offset.Zero, Offset(90f, 30f), NestedScrollSource.UserInput))
    }

    @Test
    fun doesNotInterfereWithMotionAlreadyConsumedByTheList() {
        assertEquals(Offset.Zero, SheetContentScrollConnection.onPostScroll(Offset(0f, 180f), Offset.Zero, NestedScrollSource.UserInput))
    }

    @Test
    fun consumesDownwardFlingRemainder() = runBlocking {
        assertEquals(Velocity(0f, 1600f), SheetContentScrollConnection.onPostFling(Velocity(0f, 900f), Velocity(80f, 1600f)))
    }

    @Test
    fun leavesUpwardFlingAvailable() = runBlocking {
        assertEquals(Velocity.Zero, SheetContentScrollConnection.onPostFling(Velocity.Zero, Velocity(40f, -900f)))
    }
}
