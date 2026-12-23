package com.alanbutidk.wakelaunch.shizuku

import kotlin.system.exitProcess

/** Runs in a Shizuku process as the shell user (or root), not inside the app. */
class ShellService : IShellService.Stub() {
    override fun destroy() {
        exitProcess(0)
    }

    override fun startListening(userId: Int): String = runCatching {
        val process = ProcessBuilder(
            "am",
            "start-foreground-service",
            "--user",
            userId.toString(),
            "-n",
            "com.alanbutidk.wakelaunch/.service.ListenService",
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText().trim()
        val code = process.waitFor()
        if (code == 0 && "Error" !in output) "" else output.ifEmpty { "am exited with $code" }
    }.getOrElse { it.toString() }
}
