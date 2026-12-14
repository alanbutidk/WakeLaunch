package com.alanbutidk.agemini.agent

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

class PermissionActivity : ComponentActivity() {
    private val request = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val wanted = intent.getStringArrayExtra(EXTRA)
        if (wanted == null || wanted.isEmpty()) {
            finish()
            return
        }
        request.launch(wanted)
    }

    companion object {
        private const val EXTRA = "permissions"

        fun launch(ctx: Context, permissions: List<String>) {
            ctx.startActivity(
                Intent(ctx, PermissionActivity::class.java)
                    .putExtra(EXTRA, permissions.toTypedArray())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
