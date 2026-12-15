package com.victorious.cam.streamout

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
 * Foreground service that keeps the process alive while VictorCam streams out or serves the local
 * preview, and shows a persistent notification with a Stop action. It owns no media itself.
 */
class StreamOutService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            StreamOutController.stopAll()
            stopSelf()
            return START_NOT_STICKY
        }
        ensureChannel(this)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var t = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            if (StreamOutController.usesMicrophone) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            t
        } else 0
        // Always enter the foreground first: startForegroundService() requires it even if we stop right away.
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), type)
        if (!StreamOutController.anythingRunning) {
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
            this, 1, Intent(this, StreamOutService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle(getString(R.string.stream_out_notif_title))
            .setContentText(getString(R.string.stream_out_notif_text))
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, getString(R.string.stream_out_stop), stop)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "victorcam_stream_out"
        private const val NOTIFICATION_ID = 4107
        const val ACTION_STOP = "com.victorious.cam.action.STREAM_OUT_STOP"

        /** Starts or stops the service to match whether anything is running. */
        fun sync(context: Context) {
            val intent = Intent(context, StreamOutService::class.java)
            if (StreamOutController.anythingRunning) {
                try {
                    context.startForegroundService(intent)
                } catch (_: Exception) {
                    // Not allowed from the background; the session still runs while the activity lives.
                }
            } else {
                context.stopService(intent)
            }
        }

        private fun ensureChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, context.getString(R.string.stream_out_notif_title), NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
    }
}
