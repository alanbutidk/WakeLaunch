package com.alanbutidk.agemini.auth

import android.net.Uri
import com.alanbutidk.agemini.net.GeminiApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Creates (or finds) a Gemini API key in the user's AI Studio project using their Google OAuth token.
 * The key is bound to a service account and restricted to the Gemini API.
 */
object AutoKey {
    private const val KEY_NAME = "AGemini"
    private const val ACCOUNT_ID = "agemini-key"
    private const val SERVICE = "generativelanguage.googleapis.com"
    private const val PROJECT_PREFIX = "gen-lang-client-"

    private val http = GeminiApi.http.newBuilder().readTimeout(30, TimeUnit.SECONDS).build()
    private val jsonType = "application/json".toMediaType()

    class HttpError(val code: Int, message: String) : Exception(message)

    suspend fun provision(token: String): String = withContext(Dispatchers.IO) {
        val project = stage("finding your Gemini project") { findProject(token) }
        stage("turning on the Gemini API") { enableService(token, project) }
        stage("looking for an existing key") { existingKey(token, project) }?.let { return@withContext it }
        val email = stage("creating the service account") { ensureServiceAccount(token, project) }
        stage("creating the key") { createKey(token, project, email) }
    }

    private inline fun <T> stage(what: String, block: () -> T): T = try {
        block()
    } catch (e: HttpError) {
        throw HttpError(e.code, "Auto key failed while $what: ${e.message}")
    }

    private fun call(token: String, method: String, url: String, body: JSONObject? = null): JSONObject {
        val payload = if (method == "GET") null else (body ?: JSONObject()).toString().toRequestBody(jsonType)
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .method(method, payload)
            .build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw HttpError(response.code, errorMessage(text, response.code))
            return if (text.isBlank()) JSONObject() else JSONObject(text)
        }
    }

    private fun errorMessage(raw: String, code: Int): String =
        runCatching { JSONObject(raw).getJSONObject("error").getString("message") }.getOrElse { "HTTP $code" }

    private fun findProject(token: String): String {
        val ids = ArrayList<String>()
        var page: String? = null
        do {
            val url = "https://cloudresourcemanager.googleapis.com/v3/projects:search?pageSize=100" +
                (page?.let { "&pageToken=" + Uri.encode(it) } ?: "")
            val result = call(token, "GET", url)
            val projects = result.optJSONArray("projects")
            if (projects != null) {
                for (i in 0 until projects.length()) {
                    val project = projects.getJSONObject(i)
                    if (project.optString("state") == "ACTIVE") ids.add(project.getString("projectId"))
                }
            }
            page = result.optString("nextPageToken").ifEmpty { null }
        } while (page != null)
        return ids.firstOrNull { it.startsWith(PROJECT_PREFIX) }
            ?: throw HttpError(
                404,
                "No Gemini project found. Open aistudio.google.com once and accept the terms, " +
                    "which creates one, then try again.",
            )
    }

    private fun keyString(token: String, name: String): String =
        call(token, "GET", "https://apikeys.googleapis.com/v2/$name/keyString").getString("keyString")

    private fun existingKey(token: String, project: String): String? {
        var page: String? = null
        do {
            val url = "https://apikeys.googleapis.com/v2/projects/$project/locations/global/keys?pageSize=100" +
                (page?.let { "&pageToken=" + Uri.encode(it) } ?: "")
            val result = call(token, "GET", url)
            val keys = result.optJSONArray("keys")
            if (keys != null) {
                for (i in 0 until keys.length()) {
                    val key = keys.getJSONObject(i)
                    if (key.optString("displayName") == KEY_NAME) return keyString(token, key.getString("name"))
                }
            }
            page = result.optString("nextPageToken").ifEmpty { null }
        } while (page != null)
        return null
    }

    private suspend fun enableService(token: String, project: String) {
        val operation = call(
            token,
            "POST",
            "https://serviceusage.googleapis.com/v1/projects/$project/services/$SERVICE:enable",
        )
        awaitOperation(token, "https://serviceusage.googleapis.com/v1/", operation)
    }

    private fun ensureServiceAccount(token: String, project: String): String {
        try {
            call(
                token,
                "POST",
                "https://iam.googleapis.com/v1/projects/$project/serviceAccounts",
                JSONObject()
                    .put("accountId", ACCOUNT_ID)
                    .put("serviceAccount", JSONObject().put("displayName", KEY_NAME)),
            )
        } catch (e: HttpError) {
            if (e.code != 409) throw e
        }
        return "$ACCOUNT_ID@$project.iam.gserviceaccount.com"
    }

    private suspend fun createKey(token: String, project: String, email: String): String {
        val body = JSONObject()
            .put("displayName", KEY_NAME)
            .put("serviceAccountEmail", email)
            .put(
                "restrictions",
                JSONObject().put("apiTargets", JSONArray().put(JSONObject().put("service", SERVICE))),
            )
        var attempt = 0
        while (true) {
            try {
                val operation = call(
                    token,
                    "POST",
                    "https://apikeys.googleapis.com/v2/projects/$project/locations/global/keys",
                    body,
                )
                val done = awaitOperation(token, "https://apikeys.googleapis.com/v2/", operation)
                return keyString(token, done.getJSONObject("response").getString("name"))
            } catch (e: HttpError) {
                if (attempt++ >= 3 || (e.code != 400 && e.code != 404)) throw e
                delay(4000)
            }
        }
    }

    private suspend fun awaitOperation(token: String, base: String, first: JSONObject): JSONObject {
        var operation = first
        repeat(40) {
            if (operation.optBoolean("done")) {
                operation.optJSONObject("error")?.let { throw HttpError(500, it.optString("message", "Operation failed")) }
                return operation
            }
            delay(1500)
            operation = call(token, "GET", base + operation.getString("name"))
        }
        throw HttpError(504, "Timed out waiting for Google")
    }
}
