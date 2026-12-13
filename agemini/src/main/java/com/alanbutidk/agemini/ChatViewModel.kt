package com.alanbutidk.agemini

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alanbutidk.agemini.auth.TokenCache
import com.alanbutidk.agemini.data.Config
import com.alanbutidk.agemini.data.Prefs
import com.alanbutidk.agemini.net.Credential
import com.alanbutidk.agemini.net.GeminiApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ChatViewModel(app: Application) : AndroidViewModel(app) {
    data class Msg(val fromUser: Boolean, val text: String)

    data class Ui(
        val messages: List<Msg> = emptyList(),
        val busy: Boolean = false,
        val error: String? = null,
    )

    private val prefs = Prefs(app)
    val ui = MutableStateFlow(Ui())
    val config: StateFlow<Config> = prefs.config.stateIn(viewModelScope, SharingStarted.Eagerly, Config())

    /** Set by the hosting activity; resolves an API key or a Google OAuth token. */
    var credentials: (suspend () -> Credential)? = null

    private var job: Job? = null

    fun send(text: String) {
        val prompt = text.trim()
        if (prompt.isEmpty() || ui.value.busy) return
        val history = ui.value.messages + Msg(true, prompt)
        ui.value = Ui(messages = history + Msg(false, ""), busy = true)
        job = viewModelScope.launch {
            try {
                val cfg = prefs.config.first()
                val cred = credentials?.invoke() ?: error("No credentials available")
                val turns = history.map { GeminiApi.Turn.text(if (it.fromUser) "user" else "model", it.text) }
                GeminiApi.streamChat(cred, cfg.chatModel, cfg.system, turns).collect { event ->
                    // No tools are passed yet, so only the visible text matters here.
                    if (event is GeminiApi.ChatEvent.Delta) {
                        ui.update { s ->
                            val last = s.messages.last()
                            s.copy(messages = s.messages.dropLast(1) + last.copy(text = last.text + event.text))
                        }
                    }
                }
                ui.update { it.copy(busy = false) }
            } catch (c: CancellationException) {
                ui.update { it.copy(busy = false) }
                throw c
            } catch (t: Throwable) {
                val message = t.message ?: t.toString()
                if (message.startsWith("HTTP 401")) TokenCache.clear()
                ui.update { s ->
                    val trimmed = if (s.messages.lastOrNull()?.text.isNullOrEmpty()) s.messages.dropLast(1) else s.messages
                    s.copy(busy = false, error = message, messages = trimmed)
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
    }

    fun newChat() {
        job?.cancel()
        ui.value = Ui()
    }

    fun dismissError() = ui.update { it.copy(error = null) }

    fun saveConfig(c: Config) {
        viewModelScope.launch { prefs.save(c) }
    }
}
