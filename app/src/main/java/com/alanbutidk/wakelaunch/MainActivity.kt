package com.alanbutidk.wakelaunch

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.alanbutidk.wakelaunch.ui.MainScreen
import com.alanbutidk.wakelaunch.ui.WakeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WakeTheme {
                MainScreen()
            }
        }
    }
}
