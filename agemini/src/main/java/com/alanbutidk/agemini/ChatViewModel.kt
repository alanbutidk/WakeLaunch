package com.alanbutidk.agemini

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alanbutidk.agemini.agent.AgentTools
import com.alanbutidk.agemini.agent.Media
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
import org.json.JSONObject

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
                runChat(cred, cfg, history)
                ui.update { it.copy(busy = false) }
            } catch (c: CancellationException) {
                ui.update { it.copy(busy = false) }
                throw c
            } catch (t: Throwable) {
                val message = t.message ?: t.toString()
                val keyRejected = message.startsWith("HTTP 403") ||
                    (message.startsWith("HTTP 400") && message.contains("API key", ignoreCase = true))
                if (message.startsWith("HTTP 401") || keyRejected) TokenCache.clear()
                ui.update { s ->
                    val trimmed = if (s.messages.lastOrNull()?.text.isNullOrEmpty()) s.messages.dropLast(1) else s.messages
                    s.copy(busy = false, error = message, messages = trimmed)
                }
            }
        }
    }

    /** Streams the reply, running any tools the model asks for until it answers. */
    private suspend fun runChat(cred: Credential, cfg: Config, history: List<Msg>) {
        val tools = if (cfg.agentTools) AgentTools.declarations(live = false) else null
        val system = AgentTools.systemPrompt(cfg.system, cfg.agentTools, live = false)
        val turns = history.filter { it.text.isNotEmpty() }
            .map { GeminiApi.Turn.text(if (it.fromUser) "user" else "model", it.text) }
            .toMutableList()
        repeat(MAX_TOOL_ROUNDS) {
            val parts = mutableListOf<JSONObject>()
            var needBreak = ui.value.messages.last().text.isNotEmpty()
            GeminiApi.streamChat(cred, cfg.chatModel, system, turns, tools).collect { event ->
                when (event) {
                    is GeminiApi.ChatEvent.Delta -> {
                        append(if (needBreak) "\n\n" + event.text else event.text)
                        needBreak = false
                    }
                    is GeminiApi.ChatEvent.Part -> parts.add(event.raw)
                }
            }
            val calls = parts.mapNotNull { it.optJSONObject("functionCall") }
            if (calls.isEmpty()) {
                if (ui.value.messages.last().text.isEmpty()) append("Done.")
                return
            }
            turns.add(GeminiApi.Turn("model", parts))
            val results = mutableListOf<JSONObject>()
            val images = mutableListOf<JSONObject>()
            for (call in calls) {
                val name = call.optString("name")
                val args = call.optJSONObject("args") ?: JSONObject()
                val out = AgentTools.execute(getApplication<Application>(), name, args, live = false)
                val response = JSONObject().put("name", name).put("response", out.response)
                if (call.has("id")) response.put("id", call.getString("id"))
                results.add(JSONObject().put("functionResponse", response))
                out.image?.let { images.add(Media.inlinePart("image/jpeg", it)) }
            }
            turns.add(GeminiApi.Turn("user", results + images))
        }
        error("Stopped after too many tool calls")
    }

    private fun append(chunk: String) = ui.update { s ->
        val last = s.messages.last()
        s.copy(messages = s.messages.dropLast(1) + last.copy(text = last.text + chunk))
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

    private companion object {
        const val MAX_TOOL_ROUNDS = 8
    }
}
