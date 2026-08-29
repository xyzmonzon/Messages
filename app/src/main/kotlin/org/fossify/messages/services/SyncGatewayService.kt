package org.fossify.messages.services

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import org.fossify.messages.R
import org.fossify.messages.sync.SyncGateway

/**
 * Keeps the [SyncGateway] alive while the phone is acting as the sync master: a foreground service
 * with the `remoteMessaging` type (the lane Android added for cross-device message transfer). Holds
 * the relay connection and the liveness loop for as long as the user has linked devices.
 *
 * Started with the relay target as extras (from a debug trigger during bring-up; from saved config
 * once pairing exists).
 */
class SyncGatewayService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()

        val host = intent?.getStringExtra(EXTRA_HOST)
        val port = intent?.getIntExtra(EXTRA_PORT, DEFAULT_PORT) ?: DEFAULT_PORT
        val account = intent?.getStringExtra(EXTRA_ACCOUNT) ?: DEFAULT_ACCOUNT
        if (host != null) {
            SyncGateway.start(applicationContext, host, port, account)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        SyncGateway.stop()
    }

    private fun startForegroundCompat() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.app_name),
                NotificationManager.IMPORTANCE_LOW,
            )
            manager.createNotificationChannel(channel)
        }
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_messenger)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Linked-devices sync active")
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val EXTRA_HOST = "host"
        const val EXTRA_PORT = "port"
        const val EXTRA_ACCOUNT = "account"
        const val DEFAULT_PORT = 8787
        const val DEFAULT_ACCOUNT = "default"
        private const val CHANNEL_ID = "fossify_sync_gateway"
        private const val NOTIFICATION_ID = 424242
    }
}
