package com.alanbutidk.wakelaunch.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.alanbutidk.wakelaunch.R
import com.alanbutidk.wakelaunch.WakeApp

object Launcher {
    private val main = Handler(Looper.getMainLooper())

    fun open(context: Context, pkg: String, label: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return false
        if (Settings.canDrawOverlays(context)) {
            viaOverlay(context, intent)
        } else {
            viaNotification(context, pkg, label, intent)
        }
        return true
    }

    private fun viaOverlay(context: Context, intent: Intent) {
        main.post {
            val windows = context.getSystemService(WindowManager::class.java)
            val anchor = View(context)
            val params = WindowManager.LayoutParams(
                1,
                1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT,
            )
            val added = runCatching { windows.addView(anchor, params) }.isSuccess
            main.postDelayed({ runCatching { context.startActivity(intent) } }, 120)
            if (added) main.postDelayed({ runCatching { windows.removeView(anchor) } }, 2000)
        }
    }

    private fun viaNotification(context: Context, pkg: String, label: String, intent: Intent) {
        val pending = PendingIntent.getActivity(
            context,
            pkg.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, WakeApp.CHANNEL_LAUNCH)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Wake word heard")
            .setContentText("Tap to open $label")
            .setContentIntent(pending)
            .setFullScreenIntent(pending, true)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(2, notification)
    }
}
