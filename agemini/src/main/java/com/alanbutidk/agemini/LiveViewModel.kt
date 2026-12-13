package com.alanbutidk.agemini

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alanbutidk.agemini.agent.AgentTools
import com.alanbutidk.agemini.auth.TokenCache
import com.alanbutidk.agemini.data.Prefs
import com.alanbutidk.agemini.live.LiveRuntime
import com.alanbutidk.agemini.live.LiveService
import com.alanbutidk.agemini.live.LiveSession
import com.alanbutidk.agemini.net.Credential
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject

class LiveViewModel(app: Application) : AndroidViewModel(app), LiveSession.Listener {
    data class Line(val fromUser: Boolean, val text: String)

    data class Ui(
        val state: LiveSession.State = LiveSession.State.CLOSED,
        val lines: List<Line> = emptyList(),
        val error: String? = null,
        val muted: Boolean = false,
    )

    private val prefs = Prefs(app)
    val ui = MutableStateFlow(Ui())

    /** Set by the hosting activity; resolves an API key or a Google OAuth token. */
    var credentials: (suspend () -> Credential)? = null

    private var session: LiveSession? = null

    /** Set by the hosting activity; closes it when the model ends the session. */
    var onEnded: (() -> Unit)? = null

    /** True while a tool has sent the user to another app, so the session must survive onStop. */
    @Volatile var keepAlive = false
        private set

    fun start() {
        if (session != null) return
        ui.value = Ui(state = LiveSession.State.CONNECTING)
        viewModelScope.launch {
            try {
                val cfg = prefs.config.first()
                val cred = credentials?.invoke() ?: error("No credentials available")
                val s = LiveSession(
                    cred,
                    cfg.liveModel,
                    cfg.voice,
                    AgentTools.systemPrompt(cfg.system, cfg.agentTools, live = true),
                    viewModelScope,
                    this@LiveViewModel,
                    if (cfg.agentTools) AgentTools.declarations(live = true) else null,
                    ::runTool,
                )
                LiveRuntime.stopSession = ::stop
                session = s
                s.start()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                fail(t.message ?: t.toString())
            }
        }
    }

    private suspend fun runTool(name: String, args: JSONObject): AgentTools.Output {
        val app = getApplication<Application>()
        if (name == "open_app") {
            // The microphone service has to start while we are still in the foreground.
            keepAlive = true
            LiveService.start(app)
            delay(300)
        }
        val out = AgentTools.execute(app, name, args, live = true)
        if (name == "open_app" && !out.launchedApp) keepAlive = false
        return out
    }

    /** The Live screen is visible again. */
    fun returned() {
        if (!keepAlive) return
        keepAlive = false
        LiveService.stop(getApplication<Application>())
    }

    fun fail(message: String) {
        ui.update { it.copy(state = LiveSession.State.CLOSED, error = message) }
    }

    fun stop() {
        session?.stop()
        session = null
    }

    fun toggleMute() {
        val s = session ?: return
        s.muted = !s.muted
        ui.update { it.copy(muted = s.muted) }
    }

    override fun onState(state: LiveSession.State) {
        ui.update { it.copy(state = state) }
        if (state == LiveSession.State.CLOSED) {
            session = null
            keepAlive = false
            LiveService.stop(getApplication<Application>())
        }
    }

    override fun onTranscript(fromUser: Boolean, text: String) {
        ui.update { s ->
            val last = s.lines.lastOrNull()
            val lines = if (last != null && last.fromUser == fromUser) {
                s.lines.dropLast(1) + last.copy(text = last.text + text)
            } else {
                s.lines + Line(fromUser, text)
            }
            s.copy(lines = lines.takeLast(40))
        }
    }

    override fun onError(message: String) {
        if (message.contains("401") || message.contains("403")) TokenCache.clear()
        ui.update { it.copy(error = message) }
    }

    override fun onEndRequested() {
        viewModelScope.launch { onEnded?.invoke() }
    }

    override fun onCleared() {
        LiveRuntime.stopSession = null
        LiveService.stop(getApplication<Application>())
        session?.stop()
        session = null
    }
}
