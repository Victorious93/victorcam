package com.victorious.cam.controller

/** Next thing the user has to do before the floating controller can show. */
enum class SetupStep {
    /** The first-launch disclosure has not been accepted; nothing controller-related may start. */
    ACCEPT_DISCLOSURE,

    /** "Display over other apps" is off; the bubble cannot be drawn. */
    GRANT_OVERLAY,

    /** Optional: without it the pause/resume notification can be hidden by the system. */
    ALLOW_NOTIFICATIONS,

    READY
}

object ControllerSetup {
    fun nextStep(disclosureAccepted: Boolean, overlayGranted: Boolean, notificationsGranted: Boolean): SetupStep = when {
        !disclosureAccepted -> SetupStep.ACCEPT_DISCLOSURE
        !overlayGranted -> SetupStep.GRANT_OVERLAY
        !notificationsGranted -> SetupStep.ALLOW_NOTIFICATIONS
        else -> SetupStep.READY
    }

    /** The service (and its notification) may run without the overlay permission; only the bubble needs it. */
    fun canStartService(disclosureAccepted: Boolean): Boolean = disclosureAccepted

    fun canShowBubble(disclosureAccepted: Boolean, overlayGranted: Boolean): Boolean =
        disclosureAccepted && overlayGranted
}

/** Pure geometry for the draggable bubble. */
object BubblePlacement {
    data class Point(val x: Int, val y: Int)

    /** Keeps the whole bubble on screen. */
    fun clamp(x: Int, y: Int, size: Int, screenW: Int, screenH: Int): Point =
        Point(
            x.coerceIn(0, (screenW - size).coerceAtLeast(0)),
            y.coerceIn(0, (screenH - size).coerceAtLeast(0))
        )

    /** After a drag ends, rest against the nearer vertical edge. */
    fun snapToEdge(x: Int, y: Int, size: Int, screenW: Int, screenH: Int): Point {
        val c = clamp(x, y, size, screenW, screenH)
        val left = c.x + size / 2 < screenW / 2
        return Point(if (left) 0 else (screenW - size).coerceAtLeast(0), c.y)
    }

    /** A touch that moved less than [slopPx] in both axes is a tap, not a drag. */
    fun isTap(dx: Int, dy: Int, slopPx: Int): Boolean =
        kotlin.math.abs(dx) <= slopPx && kotlin.math.abs(dy) <= slopPx
}
