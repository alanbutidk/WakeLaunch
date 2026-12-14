package com.alanbutidk.agemini.agent

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

/** Tools the model can call, shared by chat (function calling) and Live. */
object AgentTools {
    class Output(
        val response: JSONObject,
        /** JPEG to show the model (screenshots). */
        val image: ByteArray? = null,
        val launchedApp: Boolean = false,
        val endSession: Boolean = false,
    )

    private const val BASE_PROMPT =
        "You are AGemini, an assistant running on the user's Android phone, opened on its own or " +
            "from the WakeLaunch launcher. You can chat in text and talk in voice Live sessions. " +
            "Be concise and say plainly when you cannot do something."

    private const val TOOLS_PROMPT =
        "You have these tools: read_screen (text and controls of the app on screen), " +
            "take_screenshot (an image of the screen, Android 11 or newer) and open_app (opens an " +
            "installed app by name). Use them only when the user asks about their screen or asks " +
            "you to open an app. You cannot tap, type, scroll or change settings. " +
            PhoneActions.PROMPT + " If asked what you can do, explain this. If a tool says screen access is " +
            "off, tell the user to enable AGemini in Settings > Accessibility."

    private const val CHAT_PROMPT =
        "This is the text chat, which covers the screen. To look at another app, open it first, " +
            "or suggest a Live session, which floats over the screen."

    private const val LIVE_PROMPT =
        "This is a voice Live session, so keep replies short and natural. When the user says " +
            "they are done, say goodbye and then call end_session."

    /** The built-in prompt, followed by the user's own instructions from Settings. */
    fun systemPrompt(user: String, tools: Boolean, live: Boolean): String = listOfNotNull(
        BASE_PROMPT,
        TOOLS_PROMPT.takeIf { tools },
        CHAT_PROMPT.takeIf { tools && !live },
        LIVE_PROMPT.takeIf { tools && live },
        user.takeIf { it.isNotBlank() }?.let { "The user's own instructions:\n$it" },
    ).joinToString("\n\n")

    private const val NOT_ENABLED =
        "Screen access is off. Tell the user to turn on AGemini under Settings > Accessibility " +
            "(on a sideloaded install they may first need App info > menu > Allow restricted settings)."

    private fun fn(name: String, description: String, params: JSONObject? = null): JSONObject {
        val o = JSONObject().put("name", name).put("description", description)
        if (params != null) o.put("parameters", params)
        return o
    }

    /** `tools` array for Gemini (chat and Live setup use the same shape). */
    fun declarations(live: Boolean): JSONArray {
        val list = JSONArray()
            .put(fn("read_screen", "Returns the visible text and controls of the app currently on screen, as an indented outline."))
            .put(fn("take_screenshot", "Takes a screenshot of the whole screen and shows it to you. Use when layout, images or colours matter."))
            .put(
                fn(
                    "open_app",
                    "Opens an installed app by its name as shown on the home screen, for example \"Chrome\" or \"Settings\".",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put("properties", JSONObject().put("name", JSONObject().put("type", "STRING").put("description", "App name")))
                        .put("required", JSONArray().put("name")),
                ),
            )
        PhoneActions.declarations().forEach { list.put(it) }
        if (live) {
            list.put(fn("end_session", "Ends this voice session. Call it only when the user says they are done, after saying goodbye."))
        }
        return JSONArray().put(JSONObject().put("functionDeclarations", list))
    }

    /** Short status line for the chat UI. */
    fun describe(name: String, args: JSONObject): String = when (name) {
        "read_screen" -> "Reading your screen"
        "take_screenshot" -> "Taking a screenshot"
        "open_app" -> "Opening ${args.optString("name").ifBlank { "app" }}"
        else -> PhoneActions.describe(name, args)
    }

    private fun err(msg: String) = Output(JSONObject().put("error", msg))

    suspend fun execute(ctx: Context, name: String, args: JSONObject, live: Boolean): Output = try {
        when (name) {
            "read_screen" -> readScreen()
            "take_screenshot" -> screenshot()
            "open_app" -> openApp(ctx, args.optString("name"))
            "end_session" ->
                if (live) Output(JSONObject().put("status", "ending"), endSession = true) else err("Unknown tool: $name")
            else -> PhoneActions.execute(ctx, name, args) ?: err("Unknown tool: $name")
        }
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        err(t.message ?: t.toString())
    }

    private fun readScreen(): Output {
        val svc = AgentAccessibilityService.instance ?: return err(NOT_ENABLED)
        val text = svc.readScreen() ?: return err("Nothing readable is on screen right now")
        return Output(JSONObject().put("screen", text))
    }

    private suspend fun screenshot(): Output {
        val svc = AgentAccessibilityService.instance ?: return err(NOT_ENABLED)
        val result = svc.screenshotJpeg()
        val jpeg = result.getOrElse { return err(it.message ?: "Screenshot failed") }
        return Output(JSONObject().put("status", "ok").put("note", "The screenshot is attached as an image."), image = jpeg)
    }

    private suspend fun openApp(ctx: Context, wanted: String): Output {
        val query = wanted.trim()
        if (query.isEmpty()) return err("Missing app name")
        val pm = ctx.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcher, 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
            .filter { it.second != ctx.packageName }
            .distinctBy { it.second }
        val q = query.lowercase()
        fun rank(label: String): Int {
            val l = label.lowercase()
            return when {
                l == q -> 0
                l.startsWith(q) -> 1
                l.contains(q) -> 2
                q.contains(l) -> 3
                else -> 99
            }
        }
        val best = apps.map { it to rank(it.first) }.filter { it.second < 99 }
            .minWithOrNull(compareBy<Pair<Pair<String, String>, Int>>({ it.second }, { it.first.first.length }))?.first
        if (best == null) {
            val names = apps.map { it.first }.sorted().take(40)
            return err("No installed app matches \"$query\". Installed apps include: ${names.joinToString(", ")}")
        }
        val (label, pkg) = best
        val intent = pm.getLaunchIntentForPackage(pkg) ?: return err("$label can't be launched")
        val svc = AgentAccessibilityService.instance
        val before = svc?.topPackage()
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        delay(1500)
        val after = svc?.topPackage()
        val response = JSONObject().put("opened", label)
        if (svc != null && after != pkg && after == before) {
            response.put(
                "warning",
                "$label may not have come to the front: Android can block apps from launching others " +
                    "while they are in the background. Ask the user to tap AGemini's notification and retry.",
            )
        }
        return Output(response, launchedApp = true)
    }
}
