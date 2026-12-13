package com.alanbutidk.agemini.live

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.SystemClock
import android.util.Base64
import com.alanbutidk.agemini.agent.AgentTools
import com.alanbutidk.agemini.net.Credential
import com.alanbutidk.agemini.net.GeminiApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONArray
import org.json.JSONObject

/** One Gemini Live API session: mic (16 kHz PCM) up, model audio (24 kHz PCM) down. */
class LiveSession(
    private val cred: Credential,
    private val model: String,
    private val voice: String,
    private val system: String,
    private val scope: CoroutineScope,
    private val listener: Listener,
    private val tools: JSONArray?,
    private val runTool: suspend (String, JSONObject) -> AgentTools.Output,
) {
    enum class State { CONNECTING, LISTENING, SPEAKING, CLOSED }

    interface Listener {
        fun onState(state: State)
        fun onTranscript(fromUser: Boolean, text: String)
        fun onError(message: String)
        fun onEndRequested()
    }

    @Volatile var muted = false

    @Volatile private var closed = false
    /** True from the first model audio chunk until that audio has actually finished playing. */
    @Volatile private var speaking = false

    /** The server finished sending the current turn (audio may still be queued locally). */
    @Volatile private var turnDone = false

    /** Frames handed to the AudioTrack since the last flush. */
    @Volatile private var framesWritten = 0L

    /** Uptime (ms) at which the last chunk finished being written to the AudioTrack. */
    @Volatile private var lastWriteAt = 0L

    /** Mic stays gated until this uptime (ms), so the tail of the speaker output isn't sent. */
    @Volatile private var micHoldUntil = 0L
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private var ws: WebSocket? = null
    private var record: AudioRecord? = null
    private var track: AudioTrack? = null
    private var micJob: Job? = null
    private var playJob: Job? = null
    private var toolJob: Job? = null
    private val playback = Channel<ByteArray>(Channel.UNLIMITED)

    /** Chunks received but not yet fully written to the AudioTrack (queued or mid-write). */
    private val pending = AtomicInteger(0)

    fun start() {
        listener.onState(State.CONNECTING)
        val keyParam = cred.apiKey?.let { "?key=$it" }.orEmpty()
        val request = Request.Builder()
            .url(
                "wss://${GeminiApi.HOST}/ws/google.ai.generativelanguage.v1beta." +
                    "GenerativeService.BidiGenerateContent$keyParam",
            )
            .apply { cred.bearer?.let { header("Authorization", "Bearer $it") } }
            .build()
        ws = GeminiApi.http.newWebSocket(request, socketListener)
    }

    fun stop() = finish(null)

    private fun setupJson(): String {
        val generation = JSONObject()
            .put("responseModalities", JSONArray().put("AUDIO"))
            .put(
                "speechConfig",
                JSONObject().put(
                    "voiceConfig",
                    JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice)),
                ),
            )
        val setup = JSONObject()
            .put("model", "models/${model.removePrefix("models/")}")
            .put("generationConfig", generation)
            .put("inputAudioTranscription", JSONObject())
            .put("outputAudioTranscription", JSONObject())
        if (tools != null) setup.put("tools", tools)
        if (system.isNotBlank()) {
            setup.put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))),
            )
        }
        return JSONObject().put("setup", setup).toString()
    }

    private val socketListener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send(setupJson())
        }

        override fun onMessage(webSocket: WebSocket, text: String) = handle(text)

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) = handle(bytes.utf8())

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            finish(if (code == 1000) null else "Closed ($code) $reason".trim())
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            val http = response?.let { "HTTP ${it.code}: " }.orEmpty()
            finish(http + (t.message ?: "Connection failed"))
        }
    }

    private fun handle(text: String) {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return
        if (json.has("setupComplete")) {
            startAudio()
            listener.onState(State.LISTENING)
            return
        }
        json.optJSONObject("toolCall")?.optJSONArray("functionCalls")?.let {
            handleTools(it)
            return
        }
        if (json.has("toolCallCancellation")) {
            toolJob?.cancel()
            return
        }
        val content = json.optJSONObject("serverContent") ?: return
        if (content.optBoolean("interrupted")) flushPlayback()
        content.optJSONObject("inputTranscription")?.optString("text")
            ?.takeIf { it.isNotEmpty() }?.let { listener.onTranscript(true, it) }
        content.optJSONObject("outputTranscription")?.optString("text")
            ?.takeIf { it.isNotEmpty() }?.let { listener.onTranscript(false, it) }
        val parts = content.optJSONObject("modelTurn")?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val data = parts.optJSONObject(i)?.optJSONObject("inlineData")?.optString("data").orEmpty()
                if (data.isEmpty()) continue
                pending.incrementAndGet()
                playback.trySend(Base64.decode(data, Base64.DEFAULT))
                turnDone = false
                if (!speaking) {
                    speaking = true
                    listener.onState(State.SPEAKING)
                }
            }
        }
        if (content.optBoolean("interrupted")) {
            endSpeaking()
        } else if (content.optBoolean("turnComplete")) {
            // The server is done sending, but queued audio is still playing:
            // stay in SPEAKING until it drains (see checkDrained()).
            turnDone = true
            if (!speaking) listener.onState(State.LISTENING)
        }
    }

    private fun handleTools(calls: JSONArray) {
        toolJob = scope.launch(Dispatchers.Default) {
            val responses = JSONArray()
            var end = false
            for (i in 0 until calls.length()) {
                val call = calls.optJSONObject(i) ?: continue
                val name = call.optString("name")
                val out = runTool(name, call.optJSONObject("args") ?: JSONObject())
                out.image?.let {
                    val image = JSONObject().put("data", Base64.encodeToString(it, Base64.NO_WRAP)).put("mimeType", "image/jpeg")
                    ws?.send(JSONObject().put("realtimeInput", JSONObject().put("video", image)).toString())
                }
                responses.put(JSONObject().put("id", call.optString("id")).put("name", name).put("response", out.response))
                if (out.endSession) end = true
            }
            ws?.send(JSONObject().put("toolResponse", JSONObject().put("functionResponses", responses)).toString())
            if (end) {
                // Let the goodbye finish playing before hanging up.
                scope.launch {
                    delay(1000)
                    while (speaking && !closed) delay(100)
                    finish(null)
                    listener.onEndRequested()
                }
            }
        }
    }

    private fun endSpeaking() {
        if (!speaking) return
        speaking = false
        turnDone = false
        micHoldUntil = SystemClock.uptimeMillis() + MIC_TAIL_MS
        listener.onState(State.LISTENING)
    }

    private fun playedFrames(): Long =
        (track?.playbackHeadPosition ?: 0).toLong() and 0xFFFFFFFFL

    /** Called from the mic loop: ends SPEAKING once all received audio has really played. */
    private fun checkDrained() {
        if (!speaking || !turnDone) return
        if (pending.get() > 0) return
        val now = SystemClock.uptimeMillis()
        val played = playedFrames() >= framesWritten
        // Fallback: the AudioTrack buffer is at most ~1 s, so this long after the last
        // write nothing can still be playing even if the head position is unreliable.
        val timedOut = now - lastWriteAt > DRAIN_TIMEOUT_MS
        if (played || timedOut) endSpeaking()
    }

    private fun flushPlayback() {
        while (playback.tryReceive().isSuccess) pending.decrementAndGet() // drop queued audio
        track?.let {
            runCatching {
                it.pause()
                it.flush()
                it.play()
            }
        }
        framesWritten = playedFrames()
    }

    @SuppressLint("MissingPermission")
    private fun startAudio() {
        if (closed || record != null) return
        val inRate = 16000
        val inMin = AudioRecord.getMinBufferSize(inRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            inRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(inMin, 6400),
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            finish("Microphone unavailable")
            return
        }
        // Keep references: an unreferenced effect can be garbage-collected and released.
        if (AcousticEchoCanceler.isAvailable()) {
            aec = runCatching { AcousticEchoCanceler.create(rec.audioSessionId)?.also { it.enabled = true } }.getOrNull()
        }
        if (NoiseSuppressor.isAvailable()) {
            ns = runCatching { NoiseSuppressor.create(rec.audioSessionId)?.also { it.enabled = true } }.getOrNull()
        }
        record = rec

        val outRate = 24000
        val outMin = AudioTrack.getMinBufferSize(outRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val out = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(outRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(outMin, 48000))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        out.play()
        track = out

        rec.startRecording()
        micJob = scope.launch(Dispatchers.IO) {
            val buf = ByteArray(3200)
            while (isActive && !closed) {
                val n = rec.read(buf, 0, buf.size)
                if (n < 0) break
                checkDrained()
                // Don't feed the model its own voice back: gate the mic while it is speaking
                // (and briefly after), otherwise the server treats echo as the user barging in.
                if (n == 0 || muted || speaking || SystemClock.uptimeMillis() < micHoldUntil) continue
                val b64 = Base64.encodeToString(buf, 0, n, Base64.NO_WRAP)
                ws?.send("""{"realtimeInput":{"audio":{"data":"$b64","mimeType":"audio/pcm;rate=16000"}}}""")
            }
        }
        playJob = scope.launch(Dispatchers.IO) {
            for (chunk in playback) {
                if (closed) break
                val n = out.write(chunk, 0, chunk.size)
                if (n > 0) framesWritten += n / 2
                lastWriteAt = SystemClock.uptimeMillis()
                pending.decrementAndGet()
            }
        }
    }

    private fun finish(error: String?) {
        if (closed) return
        closed = true
        micJob?.cancel()
        playJob?.cancel()
        toolJob?.cancel()
        playback.close()
        runCatching { aec?.release() }
        runCatching { ns?.release() }
        runCatching { record?.stop() }
        runCatching { record?.release() }
        runCatching { track?.stop() }
        runCatching { track?.release() }
        ws?.close(1000, null)
        if (error != null) listener.onError(error)
        listener.onState(State.CLOSED)
    }

    private companion object {
        const val MIC_TAIL_MS = 300L
        const val DRAIN_TIMEOUT_MS = 1500L
    }
}
