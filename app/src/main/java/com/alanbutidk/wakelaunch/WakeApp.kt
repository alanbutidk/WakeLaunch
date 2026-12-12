package com.alanbutidk.wakelaunch

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager

class WakeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_LISTEN, "Listening", NotificationManager.IMPORTANCE_LOW)
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_LAUNCH, "App launch", NotificationManager.IMPORTANCE_HIGH)
        )
    }

    companion object {
        const val CHANNEL_LISTEN = "listen"
        const val CHANNEL_LAUNCH = "launch"
    }
}
