package com.victorious.cam.controller

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControllerSetupTest {
    @Test
    fun disclosureComesFirst() {
        assertEquals(SetupStep.ACCEPT_DISCLOSURE, ControllerSetup.nextStep(false, true, true))
        assertFalse(ControllerSetup.canStartService(false))
        assertFalse(ControllerSetup.canShowBubble(false, true))
    }

    @Test
    fun overlayThenNotificationsThenReady() {
        assertEquals(SetupStep.GRANT_OVERLAY, ControllerSetup.nextStep(true, false, false))
        assertEquals(SetupStep.ALLOW_NOTIFICATIONS, ControllerSetup.nextStep(true, true, false))
        assertEquals(SetupStep.READY, ControllerSetup.nextStep(true, true, true))
    }

    @Test
    fun serviceRunsWithoutOverlayPermissionButBubbleDoesNot() {
        assertTrue(ControllerSetup.canStartService(true))
        assertFalse(ControllerSetup.canShowBubble(true, false))
        assertTrue(ControllerSetup.canShowBubble(true, true))
    }

    @Test
    fun bubbleStaysOnScreen() {
        assertEquals(BubblePlacement.Point(0, 0), BubblePlacement.clamp(-50, -9, 100, 1080, 1920))
        assertEquals(BubblePlacement.Point(980, 1820), BubblePlacement.clamp(5000, 5000, 100, 1080, 1920))
        assertEquals(BubblePlacement.Point(300, 400), BubblePlacement.clamp(300, 400, 100, 1080, 1920))
        assertEquals(BubblePlacement.Point(0, 0), BubblePlacement.clamp(10, 10, 100, 50, 50))
    }

    @Test
    fun bubbleSnapsToTheNearerEdge() {
        assertEquals(BubblePlacement.Point(0, 400), BubblePlacement.snapToEdge(200, 400, 100, 1080, 1920))
        assertEquals(BubblePlacement.Point(980, 400), BubblePlacement.snapToEdge(700, 400, 100, 1080, 1920))
    }

    @Test
    fun smallMovementIsATapNotADrag() {
        assertTrue(BubblePlacement.isTap(3, -4, 8))
        assertFalse(BubblePlacement.isTap(20, 0, 8))
    }

    @Test
    fun labelsDescribeTheMode() {
        val src = listOf(SourceChoice("image", "Still image"))
        assertEquals("Live · Still image", ControllerLabels.statusLine(ControllerState(FeedMode.LIVE, "image", src)))
        assertEquals("Paused · Still image", ControllerLabels.statusLine(ControllerState(FeedMode.PAUSED, "image", src)))
        assertEquals("Blank", ControllerLabels.statusLine(ControllerState(FeedMode.BLANK)))
        assertEquals("Open VictorCam to control the feed", ControllerLabels.statusLine(ControllerState()))
        assertEquals("Live", TileLabels.subtitle(FeedMode.LIVE))
        assertEquals("Open app", TileLabels.subtitle(FeedMode.OFFLINE))
    }
}
