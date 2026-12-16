package com.victorious.cam.controller

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Notification buttons: pause/resume, blank/unblank, close. Not exported; only our PendingIntents reach it.
 * Android 10+ blocks activity launches from a receiver, so when VictorCam holds no feed the state message
 * tells the user to open it (the notification's own tap does that).
 */
class ControllerActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val ctl = LiveController.install(context)
        when (intent?.action) {
            ACTION_TOGGLE -> ctl.dispatch(ControlIntent.Toggle)
            ACTION_BLANK -> {
                val blank = ctl.state.value.mode == FeedMode.BLANK
                ctl.dispatch(if (blank) ControlIntent.Unblank else ControlIntent.Blank)
            }
            ACTION_CLOSE -> LiveControllerService.stop(context)
        }
    }

    companion object {
        const val ACTION_TOGGLE = "com.victorious.cam.action.CONTROLLER_TOGGLE"
        const val ACTION_BLANK = "com.victorious.cam.action.CONTROLLER_BLANK"
        const val ACTION_CLOSE = "com.victorious.cam.action.CONTROLLER_CLOSE"
    }
}
