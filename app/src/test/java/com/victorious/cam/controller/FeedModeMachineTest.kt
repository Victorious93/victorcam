package com.victorious.cam.controller

import org.junit.Assert.assertEquals
import org.junit.Test

class FeedModeMachineTest {
    private fun t(mode: FeedMode, intent: ControlIntent) = FeedModeMachine.reduce(mode, intent)

    @Test
    fun offlineAlwaysAsksToOpenTheApp() {
        listOf(
            ControlIntent.Start, ControlIntent.Stop, ControlIntent.Pause, ControlIntent.Resume,
            ControlIntent.Blank, ControlIntent.Unblank, ControlIntent.Toggle,
            ControlIntent.SelectSource("image"), ControlIntent.ApplySlot(0)
        ).forEach {
            assertEquals(Transition(FeedMode.OFFLINE, HostAction.OPEN_APP), t(FeedMode.OFFLINE, it))
        }
    }

    @Test
    fun toggleCyclesLivePausedLive() {
        assertEquals(Transition(FeedMode.PAUSED, HostAction.PAUSE), t(FeedMode.LIVE, ControlIntent.Toggle))
        assertEquals(Transition(FeedMode.LIVE, HostAction.RESUME), t(FeedMode.PAUSED, ControlIntent.Toggle))
    }

    @Test
    fun toggleFromBlankGoesLiveAndFromIdleStarts() {
        assertEquals(Transition(FeedMode.LIVE, HostAction.UNBLANK), t(FeedMode.BLANK, ControlIntent.Toggle))
        assertEquals(Transition(FeedMode.LIVE, HostAction.START), t(FeedMode.IDLE, ControlIntent.Toggle))
    }

    @Test
    fun blankWorksFromLiveAndPausedOnly() {
        assertEquals(Transition(FeedMode.BLANK, HostAction.BLANK), t(FeedMode.LIVE, ControlIntent.Blank))
        assertEquals(Transition(FeedMode.BLANK, HostAction.BLANK), t(FeedMode.PAUSED, ControlIntent.Blank))
        assertEquals(Transition(FeedMode.BLANK, HostAction.NONE), t(FeedMode.BLANK, ControlIntent.Blank))
        assertEquals(Transition(FeedMode.IDLE, HostAction.NONE), t(FeedMode.IDLE, ControlIntent.Blank))
    }

    @Test
    fun unblankOnlyFromBlank() {
        assertEquals(Transition(FeedMode.LIVE, HostAction.UNBLANK), t(FeedMode.BLANK, ControlIntent.Unblank))
        assertEquals(Transition(FeedMode.LIVE, HostAction.NONE), t(FeedMode.LIVE, ControlIntent.Unblank))
        assertEquals(Transition(FeedMode.PAUSED, HostAction.NONE), t(FeedMode.PAUSED, ControlIntent.Unblank))
    }

    @Test
    fun pauseOnlyFromLive() {
        assertEquals(Transition(FeedMode.PAUSED, HostAction.PAUSE), t(FeedMode.LIVE, ControlIntent.Pause))
        assertEquals(Transition(FeedMode.BLANK, HostAction.NONE), t(FeedMode.BLANK, ControlIntent.Pause))
        assertEquals(Transition(FeedMode.IDLE, HostAction.NONE), t(FeedMode.IDLE, ControlIntent.Pause))
    }

    @Test
    fun resumeAndStartGoLiveFromEveryStoppedState() {
        assertEquals(Transition(FeedMode.LIVE, HostAction.RESUME), t(FeedMode.PAUSED, ControlIntent.Resume))
        assertEquals(Transition(FeedMode.LIVE, HostAction.UNBLANK), t(FeedMode.BLANK, ControlIntent.Resume))
        assertEquals(Transition(FeedMode.LIVE, HostAction.START), t(FeedMode.IDLE, ControlIntent.Resume))
        assertEquals(Transition(FeedMode.LIVE, HostAction.START), t(FeedMode.IDLE, ControlIntent.Start))
        assertEquals(Transition(FeedMode.LIVE, HostAction.NONE), t(FeedMode.LIVE, ControlIntent.Start))
    }

    @Test
    fun stopReturnsToIdleFromAnyRunningMode() {
        listOf(FeedMode.LIVE, FeedMode.PAUSED, FeedMode.BLANK).forEach {
            assertEquals(Transition(FeedMode.IDLE, HostAction.STOP), t(it, ControlIntent.Stop))
        }
        assertEquals(Transition(FeedMode.IDLE, HostAction.NONE), t(FeedMode.IDLE, ControlIntent.Stop))
    }

    @Test
    fun selectingASourceOrPresetAlwaysEndsLive() {
        listOf(FeedMode.IDLE, FeedMode.LIVE, FeedMode.PAUSED, FeedMode.BLANK).forEach {
            assertEquals(Transition(FeedMode.LIVE, HostAction.SELECT_SOURCE), t(it, ControlIntent.SelectSource("video_file")))
            assertEquals(Transition(FeedMode.LIVE, HostAction.APPLY_SLOT), t(it, ControlIntent.ApplySlot(2)))
        }
    }
}
