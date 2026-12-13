package com.alanbutidk.agemini

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.alanbutidk.agemini.auth.AuthHelper
import com.alanbutidk.agemini.auth.CredentialSource
import com.alanbutidk.agemini.data.Prefs
import com.alanbutidk.agemini.ui.AGeminiTheme
import com.alanbutidk.agemini.ui.LiveScreen

class LiveActivity : ComponentActivity() {
    private val vm: LiveViewModel by viewModels()
    private val auth = AuthHelper(this)

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasPermission(Manifest.permission.RECORD_AUDIO)) vm.start() else vm.fail("Microphone permission denied")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val source = CredentialSource(Prefs(applicationContext), auth)
        vm.credentials = { source.get() }
        vm.onEnded = { finish() }
        setContent {
            AGeminiTheme {
                LiveScreen(vm, onEnd = { finish() }, onRetry = ::begin)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.returned()
        begin()
    }

    override fun onStop() {
        // Don't hold the mic in the background, unless the agent just opened an app for the user.
        if (!vm.keepAlive || isFinishing) vm.stop()
        super.onStop()
    }

    override fun onDestroy() {
        vm.credentials = null
        vm.onEnded = null
        super.onDestroy()
    }

    private fun hasPermission(name: String) =
        ContextCompat.checkSelfPermission(this, name) == PackageManager.PERMISSION_GRANTED

    private fun begin() {
        val wanted = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            // For the Stop notification shown while you are in another app.
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filterNot(::hasPermission)
        if (wanted.isEmpty()) vm.start() else permissions.launch(wanted.toTypedArray())
    }
}
