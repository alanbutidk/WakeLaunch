package com.alanbutidk.wakelaunch.shizuku

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.alanbutidk.wakelaunch.MainActivity
import com.alanbutidk.wakelaunch.R
import com.alanbutidk.wakelaunch.WakeApp
import com.alanbutidk.wakelaunch.service.ListenState
import rikka.shizuku.Shizuku
import kotlin.concurrent.thread

/**
 * Keeps the process alive after boot until Shizuku connects. Shizuku only hands its binder to apps
 * that are running when it starts, and it may start well after BOOT_COMPLETED (it waits for Wi-Fi).
 */
class AutoStartService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var binding = false

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(packageName, ShellService::class.java.name))
            .daemon(false)
            .processNameSuffix("shell")
            .version(packageManager.getPackageInfo(packageName, 0).versionCode)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val shell = IShellService.Stub.asInterface(binder)
            // "am" calls back into this app, so keep it off the main thread.
            thread {
                val error = runCatching { shell.startListening(Process.myUid() / 100000) }
                    .getOrElse { it.toString() }
                main.post { finish(error) }
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            binding = false
        }
    }

    private val onBinder = Shizuku.OnBinderReceivedListener { connect() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            stopSelf()
            return START_NOT_STICKY
        }
        ServiceCompat.startForeground(
            this,
            ID_WAITING,
            notification("Waiting for Shizuku to start listening", ongoing = true),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        Shizuku.removeBinderReceivedListener(onBinder)
        Shizuku.addBinderReceivedListenerSticky(onBinder, main)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(onBinder)
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun connect() {
        if (binding) return
        if (ListenState.running.value) {
            stopSelf()
            return
        }
        val mic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
        when {
            mic != PackageManager.PERMISSION_GRANTED -> fail("Microphone permission is missing")
            !AutoStart.hasPermission() -> fail("Shizuku permission is missing")
            else -> {
                binding = true
                runCatching { Shizuku.bindUserService(args, connection) }
                    .onFailure { fail("Could not reach Shizuku: ${it.message}") }
            }
        }
    }

    private fun finish(error: String) {
        runCatching { Shizuku.unbindUserService(args, connection, true) }
        if (error.isEmpty()) stopSelf() else fail(error)
    }

    private fun fail(reason: String) {
        Log.w("WakeLaunch", "Auto start failed: $reason")
        getSystemService(NotificationManager::class.java)
            .notify(ID_FAILED, notification("Auto start failed: $reason", ongoing = false))
        stopSelf()
    }

    private fun notification(text: String, ongoing: Boolean): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, WakeApp.CHANNEL_LISTEN)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("WakeLaunch")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
        if (ongoing) {
            val cancel = PendingIntent.getService(
                this,
                2,
                Intent(this, AutoStartService::class.java).setAction(ACTION_CANCEL),
                PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, "Cancel", cancel)
        }
        return builder.build()
    }

    private companion object {
        const val ACTION_CANCEL = "com.alanbutidk.wakelaunch.CANCEL_AUTOSTART"
        const val ID_WAITING = 3
        const val ID_FAILED = 4
    }
}
