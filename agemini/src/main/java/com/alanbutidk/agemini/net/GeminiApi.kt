package com.alanbutidk.agemini.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.job
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class Credential(val apiKey: String? = null, val bearer: String? = null)

object GeminiApi {
    const val HOST = "generativelanguage.googleapis.com"
    private const val BASE = "https://$HOST/v1beta"

    val http: OkHttpClient = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    /** One conversation turn; [parts] are raw Gemini part objects (text, inlineData, functionCall, ...). */
    class Turn(val role: String, val parts: List<JSONObject>) {
        companion object {
            fun text(role: String, text: String) = Turn(role, listOf(JSONObject().put("text", text)))
        }
    }

    sealed interface ChatEvent {
        /** Visible text to append to the reply. */
        data class Delta(val text: String) : ChatEvent

        /** A raw model part (kept verbatim, including thought signatures) for the history. */
        data class Part(val raw: JSONObject) : ChatEvent
    }

    private fun Request.Builder.auth(cred: Credential) = apply {
        cred.apiKey?.let { header("x-goog-api-key", it) }
        cred.bearer?.let { header("Authorization", "Bearer $it") }
    }

    private fun errorText(raw: String?): String =
        runCatching { JSONObject(raw.orEmpty()).getJSONObject("error").getString("message") }
            .getOrElse { raw?.take(300).orEmpty() }

    fun streamChat(
        cred: Credential,
        model: String,
        system: String,
        turns: List<Turn>,
        tools: JSONArray? = null,
    ): Flow<ChatEvent> = flow {
        val contents = JSONArray()
        turns.forEach { t ->
            contents.put(JSONObject().put("role", t.role).put("parts", JSONArray(t.parts)))
        }
        val body = JSONObject().put("contents", contents)
        if (tools != null) body.put("tools", tools)
        if (system.isNotBlank()) {
            body.put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))),
            )
        }
        val request = Request.Builder()
            .url("$BASE/models/${model.removePrefix("models/")}:streamGenerateContent?alt=sse")
            .auth(cred)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val call = http.newCall(request)
        currentCoroutineContext().job.invokeOnCompletion { call.cancel() }
        call.execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}: ${errorText(resp.body?.string())}")
            val source = resp.body!!.source()
            while (true) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val json = runCatching { JSONObject(line.removePrefix("data:").trim()) }.getOrNull() ?: continue
                val parts = json.optJSONArray("candidates")
                    ?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: continue
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    if (part.optBoolean("thought")) continue
                    val text = part.optString("text")
                    if (text.isNotEmpty()) emit(ChatEvent.Delta(text))
                    // Keep text and function calls verbatim: Gemini 3 needs the thought
                    // signatures echoed back with the function call.
                    if (text.isNotEmpty() || part.has("functionCall")) emit(ChatEvent.Part(part))
                }
            }
        }
    }.flowOn(Dispatchers.IO)
}
