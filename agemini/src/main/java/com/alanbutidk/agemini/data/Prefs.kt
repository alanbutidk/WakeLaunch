package com.alanbutidk.agemini.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

const val DEFAULT_CHAT_MODEL = "gemini-flash-latest"
const val DEFAULT_LIVE_MODEL = "gemini-3.1-flash-live-preview"

enum class AuthMode { API_KEY, GOOGLE }

data class Config(
    val authMode: AuthMode = AuthMode.API_KEY,
    val apiKey: String = "",
    val chatModel: String = DEFAULT_CHAT_MODEL,
    val liveModel: String = DEFAULT_LIVE_MODEL,
    val voice: String = "Puck",
    val system: String = "",
)

private val Context.store by preferencesDataStore("agemini")

class Prefs(private val context: Context) {
    private val authKey = stringPreferencesKey("auth")
    private val apiKeyKey = stringPreferencesKey("api_key")
    private val chatKey = stringPreferencesKey("chat_model")
    private val liveKey = stringPreferencesKey("live_model")
    private val voiceKey = stringPreferencesKey("voice")
    private val systemKey = stringPreferencesKey("system")

    val config: Flow<Config> = context.store.data.map { p ->
        Config(
            authMode = if (p[authKey] == "google") AuthMode.GOOGLE else AuthMode.API_KEY,
            apiKey = p[apiKeyKey].orEmpty(),
            chatModel = p[chatKey]?.ifBlank { null } ?: DEFAULT_CHAT_MODEL,
            liveModel = p[liveKey]?.ifBlank { null } ?: DEFAULT_LIVE_MODEL,
            voice = p[voiceKey]?.ifBlank { null } ?: "Puck",
            system = p[systemKey].orEmpty(),
        )
    }

    suspend fun save(c: Config) {
        context.store.edit {
            it[authKey] = if (c.authMode == AuthMode.GOOGLE) "google" else "key"
            it[apiKeyKey] = c.apiKey
            it[chatKey] = c.chatModel
            it[liveKey] = c.liveModel
            it[voiceKey] = c.voice
            it[systemKey] = c.system
        }
    }
}
