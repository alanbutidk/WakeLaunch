package com.alanbutidk.wakelaunch.service

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.IBinder
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.alanbutidk.wakelaunch.MainActivity
import com.alanbutidk.wakelaunch.R
import com.alanbutidk.wakelaunch.WakeApp
import com.alanbutidk.wakelaunch.audio.WakeEngine
import com.alanbutidk.wakelaunch.data.Binding
import com.alanbutidk.wakelaunch.data.BuiltinActions
import com.alanbutidk.wakelaunch.data.ModelStore
import com.alanbutidk.wakelaunch.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

object ListenState {
    val running = MutableStateFlow(false)
    val last = MutableStateFlow<String?>(null)
}

class ListenService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, ListenService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, WakeApp.CHANNEL_LISTEN)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Listening for wake words")
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .setOngoing(true)
            .build()
        ServiceCompat.startForeground(this, 1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)

        if (job == null) {
            ListenState.running.value = true
            job = scope.launch {
                runCatching { listen() }
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        ListenState.running.value = false
        super.onDestroy()
    }

    private suspend fun listen() = coroutineScope {
        val store = SettingsStore(applicationContext)
        var settings = store.flow.first()

        WakeEngine(applicationContext).use { engine ->
            engine.setWords(settings.bindings.keys)
            launch {
                store.flow.distinctUntilChanged().drop(1).collect {
                    settings = it
                    engine.setWords(it.bindings.keys)
                }
            }

            val minBuffer = AudioRecord.getMinBufferSize(
                RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            val record = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, WakeEngine.CHUNK * 8),
            )
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                return@coroutineScope
            }

            try {
                record.startRecording()
                val chunk = ShortArray(WakeEngine.CHUNK)
                var quietUntil = 0L
                var streak = 0
                while (isActive) {
                    var filled = 0
                    while (filled < chunk.size) {
                        val n = record.read(chunk, filled, chunk.size - filled)
                        if (n < 0) return@coroutineScope
                        filled += n
                    }

                    val current = settings
                    val hit = engine.process(chunk)
                        .filter { (id, score) -> score >= current.threshold && id in current.bindings }
                        .maxByOrNull { it.value }
                    if (hit == null) {
                        streak = 0
                        continue
                    }
                    streak++
                    val now = SystemClock.elapsedRealtime()
                    if (streak < HITS_NEEDED || now < quietUntil) continue

                    streak = 0
                    quietUntil = now + COOLDOWN_MS
                    engine.clearHistory()
                    fire(hit.key, current.bindings.getValue(hit.key))
                }
            } finally {
                runCatching { record.stop() }
                record.release()
            }
        }
    }

    private fun fire(word: String, binding: Binding) {
        val fallback = binding.pkg.ifBlank { binding.action }
        val label = if (binding.builtin.isNotBlank()) {
            BuiltinActions.title(binding.builtin)
        } else {
            runCatching {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(binding.pkg, 0)).toString()
            }.getOrDefault(fallback)
        }
        getSystemService(Vibrator::class.java)
            ?.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
        val opened = Launcher.open(this, binding, label)
        ListenState.last.value = "${ModelStore.title(word)} → $label" + if (opened) "" else " (nothing to launch)"
    }

    private companion object {
        const val ACTION_STOP = "com.alanbutidk.wakelaunch.STOP"
        const val RATE = 16000
        const val HITS_NEEDED = 2
        const val COOLDOWN_MS = 3000L
    }
}
