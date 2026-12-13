package com.alanbutidk.wakelaunch.data

import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.provider.Settings

class BuiltinAction(
    val id: String,
    val title: String,
    val summary: String,
    private val candidates: (Context) -> List<Intent>,
) {
    /** First candidate that some installed app can actually handle, or null. */
    fun resolve(context: Context): Intent? =
        candidates(context).firstOrNull { BuiltinActions.canHandle(context, it) }
}

object BuiltinActions {
    const val GEMINI_PKG = "com.google.android.apps.bard"
    // Gemini as system assistant is hosted by the Google app, not the Gemini app.
    const val GOOGLE_PKG = "com.google.android.googlequicksearchbox"
    const val AGEMINI_PKG = "com.alanbutidk.agemini"

    private const val VOICE_ASSIST = "android.intent.action.VOICE_ASSIST"

    val all = listOf(
        BuiltinAction(
            id = "gemini_assistant",
            title = "Gemini assistant",
            summary = "Opens Gemini's voice assistant overlay",
        ) {
            // Always package-scoped: an unscoped ASSIST shows a "complete action using" chooser.
            listOf(
                Intent(VOICE_ASSIST).setPackage(GOOGLE_PKG),
                Intent(Intent.ACTION_ASSIST).setPackage(GOOGLE_PKG),
                Intent(VOICE_ASSIST).setPackage(GEMINI_PKG),
                Intent(Intent.ACTION_ASSIST).setPackage(GEMINI_PKG),
            )
        },
        BuiltinAction(
            id = "gemini_live",
            title = "Gemini Live (camera)",
            summary = "Opens Gemini Live in camera mode",
        ) { ctx ->
            // Accessibility shortcut activity; verified on-device to open Live with camera.
            listOfNotNull(
                Intent().setComponent(
                    ComponentName(GEMINI_PKG, "$GEMINI_PKG.shellapp.VisualInterpreterShortcutActivity")
                ),
                ctx.packageManager.getLaunchIntentForPackage(GEMINI_PKG),
            )
        },
        BuiltinAction(
            id = "agemini_live",
            title = "AGemini Live",
            summary = "Opens AGemini and starts a voice session (needs AGemini installed)",
        ) { ctx ->
            listOfNotNull(
                Intent("$AGEMINI_PKG.action.LIVE").setPackage(AGEMINI_PKG),
                ctx.packageManager.getLaunchIntentForPackage(AGEMINI_PKG),
            )
        },
        BuiltinAction(
            id = "agemini_chat",
            title = "AGemini chat",
            summary = "Opens the AGemini chat (needs AGemini installed)",
        ) { ctx ->
            listOfNotNull(
                Intent("$AGEMINI_PKG.action.CHAT").setPackage(AGEMINI_PKG),
                ctx.packageManager.getLaunchIntentForPackage(AGEMINI_PKG),
            )
        },
        BuiltinAction(
            id = "gemini_app",
            title = "Gemini app",
            summary = "Opens the Gemini app",
        ) { ctx ->
            listOfNotNull(ctx.packageManager.getLaunchIntentForPackage(GEMINI_PKG))
        },
        BuiltinAction(
            id = "default_assistant",
            title = "Default assistant",
            summary = "Whatever is set as the system digital assistant",
        ) { ctx ->
            val pkg = defaultAssistantPackage(ctx)
            if (pkg != null) {
                listOf(
                    Intent(VOICE_ASSIST).setPackage(pkg),
                    Intent(Intent.ACTION_ASSIST).setPackage(pkg),
                )
            } else {
                listOf(Intent(Intent.ACTION_ASSIST), Intent(VOICE_ASSIST))
            }
        },
    )

    private fun defaultAssistantPackage(context: Context): String? = runCatching {
        Settings.Secure.getString(context.contentResolver, "assistant")
            ?.let(ComponentName::unflattenFromString)?.packageName
    }.getOrNull()

    fun find(id: String): BuiltinAction? = all.firstOrNull { it.id == id }

    fun title(id: String): String = find(id)?.title ?: id

    fun resolve(context: Context, id: String): Intent? = find(id)?.resolve(context)

    fun canHandle(context: Context, intent: Intent): Boolean =
        context.packageManager.resolveActivity(intent, 0) != null
}
