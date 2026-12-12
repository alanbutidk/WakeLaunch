package com.alanbutidk.wakelaunch.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.alanbutidk.wakelaunch.R
import com.alanbutidk.wakelaunch.WakeApp
import com.alanbutidk.wakelaunch.data.Binding
import com.alanbutidk.wakelaunch.data.BuiltinActions

object Launcher {
    private const val TAG = "WakeLaunch"
    private val main = Handler(Looper.getMainLooper())

    fun open(context: Context, binding: Binding, label: String): Boolean {
        val intent = build(context, binding)
        if (intent == null) {
            Log.w(TAG, "No activity can handle $binding")
            return false
        }
        if (Settings.canDrawOverlays(context)) {
            viaOverlay(context, intent)
        } else {
            viaNotification(context, binding.pkg.ifBlank { binding.action.ifBlank { binding.builtin } }, label, intent)
        }
        return true
    }

    private fun build(context: Context, binding: Binding): Intent? {
        val intent = if (binding.builtin.isNotBlank()) {
            BuiltinActions.resolve(context, binding.builtin) ?: custom(context, binding)
        } else {
            custom(context, binding)
        }
        return intent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun custom(context: Context, b: Binding): Intent? {
        val pm = context.packageManager
        if (b.pkg.isNotBlank() && b.cls.isNotBlank()) {
            return Intent(b.action.ifBlank { Intent.ACTION_MAIN }).apply {
                component = ComponentName(b.pkg, b.cls)
                if (b.data.isNotBlank()) data = Uri.parse(b.data)
            }
        }
        if (b.action.isBlank()) {
            return if (b.pkg.isBlank()) null else pm.getLaunchIntentForPackage(b.pkg)
        }
        val plain = Intent(b.action).apply { if (b.data.isNotBlank()) data = Uri.parse(b.data) }
        if (b.pkg.isBlank()) return plain
        val scoped = Intent(plain).setPackage(b.pkg)
        if (BuiltinActions.canHandle(context, scoped)) return scoped
        // Target app has no activity for this action: open the app itself instead of failing silently.
        Log.w(TAG, "${b.pkg} cannot handle ${b.action}, falling back to its launcher activity")
        return pm.getLaunchIntentForPackage(b.pkg) ?: scoped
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
            main.postDelayed({
                runCatching { context.startActivity(intent) }
                    .onFailure { Log.w(TAG, "startActivity failed for $intent", it) }
            }, 120)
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
