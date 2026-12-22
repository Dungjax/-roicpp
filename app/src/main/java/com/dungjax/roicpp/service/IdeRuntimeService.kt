package com.dungjax.roicpp.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

/**
 * Foreground service keeping RoiCpp build tasks, interactive PTY sessions,
 * and future clangd/lldb-dap processes resilient against Android 12+ background trimming.
 */
class IdeRuntimeService : Service() {

    override fun onCreate() {
        super.onCreate()
        createChannelIfNeeded()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val statusText = intent?.getStringExtra(EXTRA_STATUS) ?: "C++ toolchain runtime active"
        startForeground(NOTIFICATION_ID, buildNotification(statusText))
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannelIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "RoiCpp Runtime",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps C++ builds and terminal sessions active"
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(contentText: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("RoiCpp IDE")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "roicpp_runtime"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_START = "com.dungjax.roicpp.action.START_RUNTIME"
        private const val ACTION_STOP = "com.dungjax.roicpp.action.STOP_RUNTIME"
        private const val EXTRA_STATUS = "extra_status"

        fun start(context: Context, status: String = "C++ toolchain runtime active") {
            val intent = Intent(context, IdeRuntimeService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_STATUS, status)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, IdeRuntimeService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
