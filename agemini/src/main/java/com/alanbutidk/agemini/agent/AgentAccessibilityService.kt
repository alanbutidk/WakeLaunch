package com.alanbutidk.agemini.agent

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.provider.Settings
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Gives the agent eyes: a text dump of the app on screen and screenshots.
 * It never reacts to events and never performs gestures; it only answers read_screen /
 * take_screenshot tool calls.
 */
class AgentAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** Root of the top-most app window that isn't AGemini itself (its Live card floats on top). */
    private fun targetRoot(): AccessibilityNodeInfo? {
        @Suppress("DEPRECATION")
        val apps = windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .sortedByDescending { it.layer }
        for (w in apps) {
            val root = w.root ?: continue
            if (root.packageName?.toString() != packageName) return root
        }
        return rootInActiveWindow
    }

    /** Package name of the top-most app other than AGemini, or null. */
    fun topPackage(): String? = targetRoot()?.packageName?.toString()

    /** Indented text outline of what is on screen, or null if nothing could be read. */
    fun readScreen(maxChars: Int = 12_000): String? {
        val root = targetRoot() ?: return null
        val sb = StringBuilder()
        sb.append("App: ").append(root.packageName).append('\n')
        dump(root, 0, sb, maxChars)
        if (sb.length >= maxChars) sb.append("\n[truncated]")
        return sb.toString()
    }

    private fun dump(node: AccessibilityNodeInfo, depth: Int, sb: StringBuilder, max: Int) {
        if (sb.length >= max || depth > 40 || !node.isVisibleToUser) return
        val text = if (node.isPassword) "" else node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val hint = if (Build.VERSION.SDK_INT >= 26) node.hintText?.toString()?.trim().orEmpty() else ""
        val interesting = text.isNotEmpty() || desc.isNotEmpty() || node.isClickable || node.isEditable
        var next = depth
        if (interesting) {
            sb.append("  ".repeat(depth.coerceAtMost(12)))
            sb.append('[').append(node.className?.toString()?.substringAfterLast('.') ?: "View").append(']')
            if (text.isNotEmpty()) sb.append(" \"").append(text.take(300)).append('"')
            if (desc.isNotEmpty() && desc != text) sb.append(" (").append(desc.take(200)).append(')')
            if (hint.isNotEmpty() && text.isEmpty()) sb.append(" hint=").append(hint.take(80))
            if (node.isPassword) sb.append(" password-field")
            node.viewIdResourceName?.substringAfter(":id/")?.takeIf { it.isNotEmpty() }
                ?.let { sb.append(" id=").append(it) }
            val flags = buildList {
                if (node.isClickable) add("clickable")
                if (node.isEditable) add("editable")
                if (node.isCheckable) add(if (node.isChecked) "checked" else "unchecked")
                if (node.isSelected) add("selected")
                if (!node.isEnabled) add("disabled")
            }
            if (flags.isNotEmpty()) sb.append(" {").append(flags.joinToString(",")).append('}')
            sb.append('\n')
            next = depth + 1
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            dump(child, next, sb, max)
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT < 33) child.recycle()
        }
    }

    /** JPEG of the whole screen, longest side scaled to at most [maxSide] px. */
    suspend fun screenshotJpeg(maxSide: Int = 1280): Result<ByteArray> {
        if (Build.VERSION.SDK_INT < 30) {
            return Result.failure(IllegalStateException("Screenshots need Android 11 or newer"))
        }
        return suspendCancellableCoroutine { cont ->
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                ContextCompat.getMainExecutor(this),
                object : TakeScreenshotCallback {
                    override fun onSuccess(result: ScreenshotResult) {
                        val out = runCatching {
                            val hw = result.hardwareBuffer
                            try {
                                val wrapped = Bitmap.wrapHardwareBuffer(hw, result.colorSpace)
                                    ?: error("Could not read the screenshot")
                                val soft = wrapped.copy(Bitmap.Config.ARGB_8888, false)
                                    ?: error("Could not copy the screenshot")
                                Media.jpeg(soft, maxSide, 80)
                            } finally {
                                hw.close()
                            }
                        }
                        if (cont.isActive) cont.resume(out)
                    }

                    override fun onFailure(errorCode: Int) {
                        val why = if (errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                            "Screenshots are rate limited, try again in a second"
                        } else {
                            "Screenshot failed (code $errorCode)"
                        }
                        if (cont.isActive) cont.resume(Result.failure(IllegalStateException(why)))
                    }
                },
            )
        }
    }

    companion object {
        @Volatile
        var instance: AgentAccessibilityService? = null
            private set
    }
}

object AgentAccess {
    fun isEnabled(ctx: Context): Boolean {
        if (AgentAccessibilityService.instance != null) return true
        val me = ComponentName(ctx, AgentAccessibilityService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty()
        return enabled.split(':').any { it.equals(me, ignoreCase = true) }
    }

    fun openSettings(ctx: Context) {
        ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
