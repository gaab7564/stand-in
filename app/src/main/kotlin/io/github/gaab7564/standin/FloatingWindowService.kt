package io.github.gaab7564.standin

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.IBinder
import io.github.gaab7564.standin.ui.FloatingWindow

/** Keeps the floating window open while other apps are in use. */
class FloatingWindowService : Service() {
    private var window: FloatingWindow? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(
            NOTIFICATION_ID,
            notification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        if (intent?.action == ACTION_CLOSE) stopSelf()
        else if (window == null) {
            window = FloatingWindow(this, (application as StandInApp).store, ::stopSelf)
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        window?.keepOnScreen()
    }

    override fun onDestroy() {
        window?.close()
        window = null
        super.onDestroy()
    }

    private fun notification(): Notification {
        val channel =
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.floating_window),
                NotificationManager.IMPORTANCE_LOW,
            )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val open =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val close =
            PendingIntent.getService(
                this,
                1,
                Intent(this, FloatingWindowService::class.java).setAction(ACTION_CLOSE),
                PendingIntent.FLAG_IMMUTABLE,
            )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_photo_camera)
            .setContentTitle(getString(R.string.floating_window_open))
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.close), close).build())
            .setOngoing(true)
            .build()
    }

    private companion object {
        const val CHANNEL_ID = "floating-window"
        const val NOTIFICATION_ID = 1
        const val ACTION_CLOSE = "close"
    }
}
