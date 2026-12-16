package com.victorious.cam.controller

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.victorious.cam.MainActivity
import com.victorious.cam.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Quick Settings tile: tap to pause or resume the feed. If VictorCam is not holding a feed, it opens the app. */
class FeedTileService : TileService() {
    private var scope: CoroutineScope? = null
    private var job: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        val ctl = LiveController.install(this)
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        job = s.launch { ctl.state.collect { render(it) } }
    }

    override fun onStopListening() {
        scope?.cancel()
        scope = null
        job = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        LiveController.install(this).dispatch(ControlIntent.Toggle) { openApp() }
    }

    private fun render(s: ControllerState) {
        val tile = qsTile ?: return
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_feed)
        tile.label = getString(R.string.ctl_tile_label)
        tile.state = if (s.mode == FeedMode.LIVE) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = TileLabels.subtitle(s.mode)
        }
        tile.updateTile()
    }

    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

object TileLabels {
    fun subtitle(mode: FeedMode): String = when (mode) {
        FeedMode.LIVE -> "Live"
        FeedMode.PAUSED -> "Paused"
        FeedMode.BLANK -> "Blank"
        FeedMode.IDLE -> "Stopped"
        FeedMode.OFFLINE -> "Open app"
    }
}
