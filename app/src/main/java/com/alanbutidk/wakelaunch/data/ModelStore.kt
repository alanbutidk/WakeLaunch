package com.alanbutidk.wakelaunch.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

data class Word(val id: String, val custom: Boolean) {
    val title: String get() = ModelStore.title(id)
}

object ModelStore {
    private const val ASSET_WORDS = "models/words"
    private val version = Regex("_v\\d+(\\.\\d+)*$")

    fun title(id: String): String =
        id.replace(version, "").replace('_', ' ').replaceFirstChar { it.uppercase() }

    fun words(context: Context): List<Word> {
        val custom = customDir(context).listFiles().orEmpty()
            .filter { it.extension == "onnx" }
            .map { Word(it.nameWithoutExtension, true) }
        val bundled = context.assets.list(ASSET_WORDS).orEmpty()
            .filter { it.endsWith(".onnx") }
            .map { Word(it.removeSuffix(".onnx"), false) }
        return (custom + bundled).distinctBy { it.id }.sortedBy { it.title }
    }

    fun readFeature(context: Context, name: String): ByteArray =
        context.assets.open("models/$name.onnx").use { it.readBytes() }

    fun readWord(context: Context, id: String): ByteArray? {
        val file = File(customDir(context), "$id.onnx")
        if (file.exists()) return file.readBytes()
        return runCatching {
            context.assets.open("$ASSET_WORDS/$id.onnx").use { it.readBytes() }
        }.getOrNull()
    }

    fun importCustom(context: Context, uri: Uri): Boolean {
        val name = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && index >= 0) cursor.getString(index) else null
        } ?: return false
        if (!name.endsWith(".onnx")) return false
        val dir = customDir(context).apply { mkdirs() }
        val target = File(dir, File(name).name)
        val input = context.contentResolver.openInputStream(uri) ?: return false
        input.use { source -> target.outputStream().use { source.copyTo(it) } }
        return true
    }

    private fun customDir(context: Context) = File(context.filesDir, "models/words")
}
