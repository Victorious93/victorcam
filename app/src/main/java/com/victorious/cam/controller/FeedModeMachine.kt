package com.victorious.cam.controller

/** Where the feed is, from the live controller's point of view. */
enum class FeedMode {
    /** VictorCam's main screen is not holding a feed (app closed or not opened yet). */
    OFFLINE,

    /** The feed exists but its source is stopped. */
    IDLE,

    /** The source is producing frames. */
    LIVE,

    /** The last frame is frozen; the source is paused or stopped. */
    PAUSED,

    /** A black frame is shown; the source is paused or stopped. */
    BLANK
}

/** What a user (overlay, tile, notification, preset slot) asks for. */
sealed interface ControlIntent {
    data object Start : ControlIntent
    data object Stop : ControlIntent
    data object Pause : ControlIntent
    data object Resume : ControlIntent
    data object Blank : ControlIntent
    data object Unblank : ControlIntent

    /** Tile / notification toggle: LIVE <-> PAUSED, BLANK -> LIVE, IDLE -> LIVE. */
    data object Toggle : ControlIntent
    data class SelectSource(val sourceId: String) : ControlIntent
    data class ApplySlot(val slot: Int) : ControlIntent
}

/** What the host has to do to make the new mode true. */
enum class HostAction { NONE, OPEN_APP, START, STOP, PAUSE, RESUME, BLANK, UNBLANK, SELECT_SOURCE, APPLY_SLOT }

data class Transition(val mode: FeedMode, val action: HostAction)

/**
 * Pure state machine for the live controller. It only decides the next mode and which host
 * action that needs; [FeedController] runs the action and falls back to [FeedMode.IDLE] when it fails.
 */
object FeedModeMachine {
    fun reduce(mode: FeedMode, intent: ControlIntent): Transition {
        if (mode == FeedMode.OFFLINE) {
            // Nothing to drive: the only useful thing is to bring VictorCam forward.
            return Transition(FeedMode.OFFLINE, HostAction.OPEN_APP)
        }
        return when (intent) {
            ControlIntent.Start -> when (mode) {
                FeedMode.IDLE -> Transition(FeedMode.LIVE, HostAction.START)
                FeedMode.PAUSED -> Transition(FeedMode.LIVE, HostAction.RESUME)
                FeedMode.BLANK -> Transition(FeedMode.LIVE, HostAction.UNBLANK)
                else -> keep(mode)
            }
            ControlIntent.Stop ->
                if (mode == FeedMode.IDLE) keep(mode) else Transition(FeedMode.IDLE, HostAction.STOP)
            ControlIntent.Pause ->
                if (mode == FeedMode.LIVE) Transition(FeedMode.PAUSED, HostAction.PAUSE) else keep(mode)
            ControlIntent.Resume -> when (mode) {
                FeedMode.PAUSED -> Transition(FeedMode.LIVE, HostAction.RESUME)
                FeedMode.BLANK -> Transition(FeedMode.LIVE, HostAction.UNBLANK)
                FeedMode.IDLE -> Transition(FeedMode.LIVE, HostAction.START)
                else -> keep(mode)
            }
            ControlIntent.Blank ->
                if (mode == FeedMode.LIVE || mode == FeedMode.PAUSED) Transition(FeedMode.BLANK, HostAction.BLANK)
                else keep(mode)
            ControlIntent.Unblank ->
                if (mode == FeedMode.BLANK) Transition(FeedMode.LIVE, HostAction.UNBLANK) else keep(mode)
            ControlIntent.Toggle -> when (mode) {
                FeedMode.LIVE -> Transition(FeedMode.PAUSED, HostAction.PAUSE)
                FeedMode.PAUSED -> Transition(FeedMode.LIVE, HostAction.RESUME)
                FeedMode.BLANK -> Transition(FeedMode.LIVE, HostAction.UNBLANK)
                FeedMode.IDLE -> Transition(FeedMode.LIVE, HostAction.START)
                FeedMode.OFFLINE -> keep(mode)
            }
            is ControlIntent.SelectSource -> Transition(FeedMode.LIVE, HostAction.SELECT_SOURCE)
            is ControlIntent.ApplySlot -> Transition(FeedMode.LIVE, HostAction.APPLY_SLOT)
        }
    }

    private fun keep(mode: FeedMode) = Transition(mode, HostAction.NONE)
}
