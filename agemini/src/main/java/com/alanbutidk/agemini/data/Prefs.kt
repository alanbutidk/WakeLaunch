package com.alanbutidk.agemini.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

const val DEFAULT_CHAT_MODEL = "gemini-flash-latest"
const val DEFAULT_LIVE_MODEL = "gemini-3.1-flash-live-preview"

enum class AuthMode { API_KEY, GOOGLE, AUTO_KEY }

data class Config(
    val authMode: AuthMode = AuthMode.API_KEY,
    val apiKey: String = "",
    val chatModel: String = DEFAULT_CHAT_MODEL,
    val liveModel: String = DEFAULT_LIVE_MODEL,
    val voice: String = "Puck",
    val system: String = "",
    /** Lets the model read the screen, take screenshots and open apps. */
    val agentTools: Boolean = true,
)

private val Context.store by preferencesDataStore("agemini")

class Prefs(private val context: Context) {
    private val authKey = stringPreferencesKey("auth")
    private val apiKeyKey = stringPreferencesKey("api_key")
    private val chatKey = stringPreferencesKey("chat_model")
    private val liveKey = stringPreferencesKey("live_model")
    private val voiceKey = stringPreferencesKey("voice")
    private val systemKey = stringPreferencesKey("system")
    private val agentKey = booleanPreferencesKey("agent_tools")
    private val autoKeyKey = stringPreferencesKey("auto_key")

    val config: Flow<Config> = context.store.data.map { p ->
        Config(
            authMode = when (p[authKey]) {
                "google" -> AuthMode.GOOGLE
                "auto" -> AuthMode.AUTO_KEY
                else -> AuthMode.API_KEY
            },
            apiKey = SecretStore.decrypt(p[apiKeyKey].orEmpty()),
            chatModel = p[chatKey]?.ifBlank { null } ?: DEFAULT_CHAT_MODEL,
            liveModel = p[liveKey]?.ifBlank { null } ?: DEFAULT_LIVE_MODEL,
            voice = p[voiceKey]?.ifBlank { null } ?: "Puck",
            system = p[systemKey].orEmpty(),
            agentTools = p[agentKey] ?: true,
        )
    }

    suspend fun save(c: Config) {
        context.store.edit {
            it[authKey] = when (c.authMode) {
                AuthMode.GOOGLE -> "google"
                AuthMode.AUTO_KEY -> "auto"
                AuthMode.API_KEY -> "key"
            }
            it[apiKeyKey] = SecretStore.encrypt(c.apiKey)
            it[chatKey] = c.chatModel
            it[liveKey] = c.liveModel
            it[voiceKey] = c.voice
            it[systemKey] = c.system
            it[agentKey] = c.agentTools
        }
    }

    suspend fun autoKey(): String = SecretStore.decrypt(context.store.data.first()[autoKeyKey].orEmpty())

    suspend fun setAutoKey(key: String) {
        context.store.edit { it[autoKeyKey] = SecretStore.encrypt(key) }
    }

    suspend fun migrateSecrets() {
        context.store.edit { p ->
            val raw = p[apiKeyKey].orEmpty()
            if (raw.isNotEmpty() && !SecretStore.isEncrypted(raw)) p[apiKeyKey] = SecretStore.encrypt(raw)
        }
    }
}
