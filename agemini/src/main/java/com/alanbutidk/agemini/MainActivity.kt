package com.alanbutidk.agemini

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import com.alanbutidk.agemini.auth.AuthHelper
import com.alanbutidk.agemini.auth.CredentialSource
import com.alanbutidk.agemini.data.Prefs
import com.alanbutidk.agemini.ui.AGeminiTheme
import com.alanbutidk.agemini.ui.ChatScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: ChatViewModel by viewModels()
    private val auth = AuthHelper(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch { Prefs(applicationContext).migrateSecrets() }
        val source = CredentialSource(Prefs(applicationContext), auth)
        vm.credentials = { source.get() }
        if (savedInstanceState == null) handle(intent)
        setContent {
            AGeminiTheme {
                ChatScreen(vm, onLive = { startActivity(Intent(this, LiveActivity::class.java)) })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onDestroy() {
        vm.credentials = null
        super.onDestroy()
    }

    /** WakeLaunch can pass a string extra "prompt" with the CHAT action. */
    private fun handle(intent: Intent?) {
        intent?.getStringExtra("prompt")?.let(vm::send)
    }
}
