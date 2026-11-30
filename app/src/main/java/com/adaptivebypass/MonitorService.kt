package com.adaptivebypass

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder

class MonitorService : Service() {
    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("monitor", "Adaptive monitoring", NotificationManager.IMPORTANCE_LOW))
        val notification = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "monitor") else @Suppress("DEPRECATION") Notification.Builder(this)
        startForeground(100, notification.setContentTitle("Adaptive Bypass")
            .setContentText("Monitoring only • hardware control unverified")
            .setSmallIcon(android.R.drawable.stat_sys_data_usb).build())
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY
    override fun onDestroy() { UnverifiedPowerPathBackend().restore(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
}
