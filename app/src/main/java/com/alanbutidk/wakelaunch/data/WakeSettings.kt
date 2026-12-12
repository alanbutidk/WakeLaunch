package com.alanbutidk.wakelaunch.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

data class WakeSettings(
    val bindings: Map<String, String> = emptyMap(),
    val threshold: Float = 0.5f,
)

class SettingsStore(context: Context) {
    private val store = context.applicationContext.dataStore

    val flow: Flow<WakeSettings> = store.data.map { prefs ->
        val json = runCatching { JSONObject(prefs[BINDINGS] ?: "{}") }.getOrDefault(JSONObject())
        val bindings = json.keys().asSequence().associateWith { json.getString(it) }
        WakeSettings(bindings, prefs[THRESHOLD] ?: 0.5f)
    }

    suspend fun bind(word: String, pkg: String?) {
        store.edit { prefs ->
            val json = runCatching { JSONObject(prefs[BINDINGS] ?: "{}") }.getOrDefault(JSONObject())
            if (pkg == null) json.remove(word) else json.put(word, pkg)
            prefs[BINDINGS] = json.toString()
        }
    }

    suspend fun setThreshold(value: Float) {
        store.edit { it[THRESHOLD] = value }
    }

    private companion object {
        val BINDINGS = stringPreferencesKey("bindings")
        val THRESHOLD = floatPreferencesKey("threshold")
    }
}
