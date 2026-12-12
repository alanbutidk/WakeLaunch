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

data class Binding(
    val pkg: String = "",
    val action: String = "",
    val data: String = "",
    val cls: String = "",
    val builtin: String = "",
)

data class WakeSettings(
    val bindings: Map<String, Binding> = emptyMap(),
    val threshold: Float = 0.5f,
)

class SettingsStore(context: Context) {
    private val store = context.applicationContext.dataStore

    val flow: Flow<WakeSettings> = store.data.map { prefs ->
        WakeSettings(readBindings(prefs[BINDINGS]), prefs[THRESHOLD] ?: 0.5f)
    }

    suspend fun setApp(word: String, pkg: String) = update(word) { it.copy(pkg = pkg) }

    suspend fun setIntent(word: String, action: String, data: String, cls: String, builtin: String) =
        update(word) { it.copy(action = action, data = data, cls = cls, builtin = builtin) }

    suspend fun clear(word: String) = update(word) { null }

    suspend fun setThreshold(value: Float) {
        store.edit { it[THRESHOLD] = value }
    }

    private suspend fun update(word: String, change: (Binding) -> Binding?) {
        store.edit { prefs ->
            val map = readBindings(prefs[BINDINGS]).toMutableMap()
            val next = change(map[word] ?: Binding())
            if (next == null || (next.pkg.isBlank() && next.action.isBlank() && next.builtin.isBlank())) {
                map.remove(word)
            } else {
                map[word] = next
            }
            prefs[BINDINGS] = writeBindings(map)
        }
    }

    private fun readBindings(raw: String?): Map<String, Binding> {
        val json = runCatching { JSONObject(raw ?: "{}") }.getOrDefault(JSONObject())
        return json.keys().asSequence().associateWith { key ->
            when (val value = json.get(key)) {
                is JSONObject -> Binding(
                    pkg = value.optString("pkg"),
                    action = value.optString("action"),
                    data = value.optString("data"),
                    cls = value.optString("cls"),
                    builtin = value.optString("builtin"),
                )
                else -> Binding(pkg = value.toString())
            }
        }
    }

    private fun writeBindings(bindings: Map<String, Binding>): String {
        val json = JSONObject()
        for ((word, b) in bindings) {
            json.put(
                word,
                JSONObject()
                    .put("pkg", b.pkg)
                    .put("action", b.action)
                    .put("data", b.data)
                    .put("cls", b.cls)
                    .put("builtin", b.builtin),
            )
        }
        return json.toString()
    }

    private companion object {
        val BINDINGS = stringPreferencesKey("bindings")
        val THRESHOLD = floatPreferencesKey("threshold")
    }
}
