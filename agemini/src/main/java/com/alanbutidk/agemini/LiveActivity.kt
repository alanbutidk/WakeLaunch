package com.alanbutidk.agemini

import android.Manifest
import android.content.pm.PackageManager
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

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.start() else vm.fail("Microphone permission denied")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val source = CredentialSource(Prefs(applicationContext), auth)
        vm.credentials = { source.get() }
        setContent {
            AGeminiTheme {
                LiveScreen(vm, onEnd = { finish() }, onRetry = ::begin)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        begin()
    }

    override fun onStop() {
        // Don't hold the mic in the background.
        vm.stop()
        super.onStop()
    }

    override fun onDestroy() {
        vm.credentials = null
        super.onDestroy()
    }

    private fun begin() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) vm.start() else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }
}
