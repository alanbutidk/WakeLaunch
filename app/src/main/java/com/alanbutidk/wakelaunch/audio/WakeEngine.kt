package com.alanbutidk.wakelaunch.audio

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import com.alanbutidk.wakelaunch.data.ModelStore
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WakeEngine(private val context: Context) : AutoCloseable {
    private class Word(val session: OrtSession, val frames: Int)

    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply { setIntraOpNumThreads(1) }
    private val mel = env.createSession(ModelStore.readFeature(context, "melspectrogram"), options)
    private val embedding = env.createSession(ModelStore.readFeature(context, "embedding_model"), options)
    private val words = LinkedHashMap<String, Word>()
    private val raw = FloatArray(RAW_SIZE)
    private val melFrames = ArrayDeque<FloatArray>()
    private val embFrames = ArrayDeque<FloatArray>()
    private var warm = 0

    init {
        repeat(MEL_WINDOW) { melFrames.addLast(FloatArray(MEL_BINS) { 1f }) }
    }

    @Synchronized
    fun setWords(ids: Set<String>) {
        words.keys.filter { it !in ids }.forEach { words.remove(it)?.session?.close() }
        for (id in ids) {
            if (id in words) continue
            val bytes = ModelStore.readWord(context, id) ?: continue
            val session = runCatching { env.createSession(bytes, options) }.getOrNull() ?: continue
            val shape = runCatching {
                (session.inputInfo.values.first().info as TensorInfo).shape
            }.getOrNull()
            if (shape == null || shape.size != 3 || shape[2] != EMB_DIM.toLong()) {
                session.close()
                continue
            }
            val frames = if (shape[1] > 0) shape[1].toInt() else DEFAULT_FRAMES
            words[id] = Word(session, frames)
        }
    }

    @Synchronized
    fun clearHistory() {
        embFrames.clear()
        warm = 0
    }

    @Synchronized
    fun process(pcm: ShortArray): Map<String, Float> {
        if (words.isEmpty()) return emptyMap()

        System.arraycopy(raw, CHUNK, raw, 0, RAW_SIZE - CHUNK)
        for (i in 0 until CHUNK) raw[RAW_SIZE - CHUNK + i] = pcm[i].toFloat()

        val spec = run(mel, raw, 1L, RAW_SIZE.toLong())
        val specFrames = spec.size / MEL_BINS
        for (f in 0 until specFrames) {
            melFrames.addLast(FloatArray(MEL_BINS) { spec[f * MEL_BINS + it] / 10f + 2f })
            if (melFrames.size > MEL_CAP) melFrames.removeFirst()
        }

        val window = FloatArray(MEL_WINDOW * MEL_BINS)
        val start = melFrames.size - MEL_WINDOW
        for (i in 0 until MEL_WINDOW) melFrames[start + i].copyInto(window, i * MEL_BINS)

        embFrames.addLast(run(embedding, window, 1L, MEL_WINDOW.toLong(), MEL_BINS.toLong(), 1L))
        if (embFrames.size > EMB_CAP) embFrames.removeFirst()
        warm++

        val scores = HashMap<String, Float>()
        for ((id, word) in words) {
            if (warm < word.frames || embFrames.size < word.frames) continue
            val input = FloatArray(word.frames * EMB_DIM)
            val base = embFrames.size - word.frames
            for (i in 0 until word.frames) embFrames[base + i].copyInto(input, i * EMB_DIM)
            scores[id] = run(word.session, input, 1L, word.frames.toLong(), EMB_DIM.toLong())[0]
        }
        return scores
    }

    @Synchronized
    override fun close() {
        words.values.forEach { it.session.close() }
        words.clear()
        mel.close()
        embedding.close()
        options.close()
    }

    private fun run(session: OrtSession, data: FloatArray, vararg shape: Long): FloatArray {
        val buffer = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buffer.put(data)
        buffer.rewind()
        OnnxTensor.createTensor(env, buffer, shape).use { tensor ->
            session.run(mapOf(session.inputNames.first() to tensor)).use { result ->
                val out = (result[0] as OnnxTensor).floatBuffer
                return FloatArray(out.remaining()).also { out.get(it) }
            }
        }
    }

    companion object {
        const val CHUNK = 1280
        private const val RAW_SIZE = CHUNK + 480
        private const val MEL_BINS = 32
        private const val MEL_WINDOW = 76
        private const val MEL_CAP = 200
        private const val EMB_DIM = 96
        private const val EMB_CAP = 64
        private const val DEFAULT_FRAMES = 16
    }
}
