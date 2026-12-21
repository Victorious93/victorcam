package com.victorious.cam.remotecam

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.victorious.cam.MainActivity
import com.victorious.cam.R

/**
 * Persistent foreground service while Phone A is hosting its camera for another VictorCam phone.
 * Always displays an ongoing notification with an instant Stop action so camera sharing is never silent.
 */
class RemoteCamHostService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            RemoteCamHostController.stop(this)
            stopSelf()
            return START_NOT_STICKY
        }
        ensureChannel(this)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), type)
        if (!RemoteCamHostController.isHosting) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, RemoteCamHostService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val modeLabel = RemoteCamHostController.state.value.mode.label
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle(getString(R.string.remote_cam_notif_title))
            .setContentText(getString(R.string.remote_cam_notif_text, modeLabel))
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, getString(R.string.remote_cam_stop), stop)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "victorcam_remote_host"
        private const val NOTIFICATION_ID = 4116
        const val ACTION_STOP = "com.victorious.cam.action.REMOTE_CAM_HOST_STOP"

        fun sync(context: Context) {
            val intent = Intent(context, RemoteCamHostService::class.java)
            if (RemoteCamHostController.isHosting) {
                try {
                    context.startForegroundService(intent)
                } catch (_: Exception) {
                    // Background FGS start restricted; session remains visible in-app while foregrounded.
                }
            } else {
                context.stopService(intent)
            }
        }

        private fun ensureChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.remote_cam_notif_channel),
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
    }
}
