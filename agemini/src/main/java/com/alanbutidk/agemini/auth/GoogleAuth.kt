package com.alanbutidk.agemini.auth

import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.alanbutidk.agemini.data.AuthMode
import com.alanbutidk.agemini.data.Prefs
import com.alanbutidk.agemini.net.Credential
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object TokenCache {
    @Volatile private var token: String? = null
    @Volatile private var at = 0L

    fun fresh(): String? = token?.takeIf { SystemClock.elapsedRealtime() - at < 50 * 60_000L }

    fun put(value: String?) {
        token = value
        at = SystemClock.elapsedRealtime()
    }

    @Volatile var keyInvalid = false

    fun clear() {
        token = null
        keyInvalid = true
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
    addOnSuccessListener { c.resume(it) }
    addOnFailureListener { c.resumeWithException(it) }
    addOnCanceledListener { c.cancel() }
}

/** Google OAuth through Google Play services (no client ID in code: matched by package + signing cert). */
class AuthHelper(private val activity: ComponentActivity) {
    private var pending: CompletableDeferred<String?>? = null

    val appContext: android.content.Context get() = activity.applicationContext

    private val launcher = activity.registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { res ->
        val token = runCatching {
            Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(res.data).accessToken
        }.getOrNull()
        pending?.complete(token)
    }

    suspend fun accessToken(): String? {
        TokenCache.fresh()?.let { return it }
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(
                listOf(
                    Scope("https://www.googleapis.com/auth/generative-language.retriever"),
                    Scope("https://www.googleapis.com/auth/cloud-platform"),
                ),
            )
            .build()
        val result = Identity.getAuthorizationClient(activity).authorize(request).await()
        val token = if (result.hasResolution()) {
            val deferred = CompletableDeferred<String?>()
            pending = deferred
            launcher.launch(IntentSenderRequest.Builder(result.pendingIntent!!.intentSender).build())
            deferred.await()
        } else {
            result.accessToken
        }
        TokenCache.put(token)
        return token
    }
}

class CredentialSource(private val prefs: Prefs, private val auth: AuthHelper) {
    suspend fun get(): Credential {
        val cfg = prefs.config.first()
        return when (cfg.authMode) {
            AuthMode.API_KEY -> {
                require(cfg.apiKey.isNotBlank()) { "Add an API key in Settings, or switch to Google account." }
                Credential(apiKey = cfg.apiKey)
            }
            AuthMode.GOOGLE -> Credential(
                bearer = auth.accessToken() ?: error("Google sign-in was cancelled or failed."),
            )
            AuthMode.AUTO_KEY -> Credential(apiKey = autoKey())
        }
    }

    private val lock = Mutex()

    private suspend fun autoKey(): String = lock.withLock {
        val context = auth.appContext
        if (TokenCache.keyInvalid) {
            TokenCache.keyInvalid = false
            prefs.setAutoKey("")
            KeyVault.clear(context)
        }
        prefs.autoKey().takeIf { it.isNotBlank() }?.let { return@withLock it }
        KeyVault.load(context)?.let {
            prefs.setAutoKey(it)
            return@withLock it
        }
        val token = auth.accessToken() ?: error("Google sign-in was cancelled or failed.")
        val key = AutoKey.provision(token)
        prefs.setAutoKey(key)
        KeyVault.save(context, key)
        key
    }
}
