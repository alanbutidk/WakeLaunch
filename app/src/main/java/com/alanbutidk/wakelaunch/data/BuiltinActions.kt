package com.alanbutidk.wakelaunch.data

import android.content.Context
import android.content.Intent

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

    private const val VOICE_ASSIST = "android.intent.action.VOICE_ASSIST"

    val all = listOf(
        BuiltinAction(
            id = "gemini_assistant",
            title = "Gemini assistant",
            summary = "Opens Gemini's voice assistant overlay",
        ) {
            listOf(
                Intent(VOICE_ASSIST).setPackage(GEMINI_PKG),
                Intent(Intent.ACTION_ASSIST).setPackage(GEMINI_PKG),
                Intent(VOICE_ASSIST),
                Intent(Intent.ACTION_ASSIST),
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
        ) {
            listOf(
                Intent(Intent.ACTION_ASSIST),
                Intent(VOICE_ASSIST),
                Intent(Intent.ACTION_VOICE_COMMAND),
            )
        },
    )

    fun find(id: String): BuiltinAction? = all.firstOrNull { it.id == id }

    fun title(id: String): String = find(id)?.title ?: id

    fun resolve(context: Context, id: String): Intent? = find(id)?.resolve(context)

    fun canHandle(context: Context, intent: Intent): Boolean =
        context.packageManager.resolveActivity(intent, 0) != null
}
