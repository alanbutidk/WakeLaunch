package com.alanbutidk.wakelaunch.shizuku

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED || !AutoStart.isEnabled(context)) return
        // A microphone service cannot be started from here, so wait for Shizuku to do it.
        runCatching {
            ContextCompat.startForegroundService(context, Intent(context, AutoStartService::class.java))
        }.onFailure { Log.w("WakeLaunch", "Could not start the boot waiter", it) }
    }
}
