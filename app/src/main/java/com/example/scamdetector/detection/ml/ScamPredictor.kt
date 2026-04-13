package com.example.scamdetector.detection.ml

import android.content.Context
import android.util.Log
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * TFLite inference engine for scam text classification.
 *
 * Supports both TinyBERT (64 tokens) and DistilBERT (128 tokens) models.
 * Features:
 *   - XNNPACK delegate for CPU optimization
 *   - Model warm-up on init
 *   - Thread-safe inference via Mutex
 *   - Graceful error handling
 */
class ScamPredictor(context: Context, modelName: String = "scam_model.tflite") {

    companion object {
        private const val TAG = "ScamPredictor"
    }

    private var tflite: Interpreter? = null
    private val mutex = Mutex()
    var isLoaded: Boolean = false
        private set
    var lastInferenceTimeMs: Long = 0
        private set
    var loadError: String? = null
        private set

    init {
        try {
            Log.d(TAG, "Loading model: $modelName")
            val modelBuffer = loadModelFile(context, modelName)
            Log.d(TAG, "Model buffer size: ${modelBuffer.capacity()} bytes")

            val options = Interpreter.Options().apply {
                setNumThreads(2)
                // XNNPACK is enabled by default in recent TFLite versions
            }

            tflite = Interpreter(modelBuffer, options)
            isLoaded = true
            Log.d(TAG, "Interpreter initialized successfully")

            // Warm up with dummy inference to pre-allocate internal buffers
            warmUp()

        } catch (e: Exception) {
            loadError = e.message ?: e.toString()
            Log.e(TAG, "Failed to load model: $loadError", e)
            isLoaded = false
        }
    }

    /**
     * Run inference on tokenized input.
     * Returns scam probability [0.0 - 1.0].
     * Thread-safe — can be called from any coroutine.
     */
    suspend fun predict(inputIds: IntArray, attentionMask: IntArray): Float = mutex.withLock {
        if (!isLoaded || tflite == null) {
            Log.w(TAG, "Model not loaded, returning 0")
            return 0f
        }

        return try {
            val startTime = System.nanoTime()

            val inputIds2D = Array(1) { inputIds }
            val attentionMask2D = Array(1) { attentionMask }
            val outputs = Array(1) { FloatArray(2) }

            val inputs = arrayOf<Any>(inputIds2D, attentionMask2D)
            tflite!!.runForMultipleInputsOutputs(inputs, mapOf(0 to outputs))

            lastInferenceTimeMs = (System.nanoTime() - startTime) / 1_000_000

            // Apply softmax and return scam probability (label 1)
            val probs = softmax(outputs[0])
            val scamProb = probs[1]

            Log.d(TAG, "Inference: ${lastInferenceTimeMs}ms, scam_prob=$scamProb")
            scamProb

        } catch (e: Exception) {
            Log.e(TAG, "Inference error", e)
            0f
        }
    }

    /**
     * Synchronous predict for non-coroutine callers.
     */
    fun predictSync(inputIds: IntArray, attentionMask: IntArray): Float {
        if (!isLoaded || tflite == null) return 0f

        return try {
            val startTime = System.nanoTime()

            val inputIds2D = Array(1) { inputIds }
            val attentionMask2D = Array(1) { attentionMask }
            val outputs = Array(1) { FloatArray(2) }

            tflite!!.runForMultipleInputsOutputs(
                arrayOf<Any>(inputIds2D, attentionMask2D),
                mapOf(0 to outputs)
            )

            lastInferenceTimeMs = (System.nanoTime() - startTime) / 1_000_000
            softmax(outputs[0])[1]

        } catch (e: Exception) {
            Log.e(TAG, "Sync inference error", e)
            0f
        }
    }

    /** Warm up the model with a dummy inference to pre-allocate buffers. */
    private fun warmUp() {
        try {
            // Detect input shape from the model
            val inputShape = tflite?.getInputTensor(0)?.shape()
            val seqLen = inputShape?.getOrNull(1) ?: 64

            val dummyIds = IntArray(seqLen) { 0 }
            val dummyMask = IntArray(seqLen) { 0 }

            val inputIds2D = Array(1) { dummyIds }
            val attMask2D = Array(1) { dummyMask }
            val outputs = Array(1) { FloatArray(2) }

            tflite!!.runForMultipleInputsOutputs(
                arrayOf<Any>(inputIds2D, attMask2D),
                mapOf(0 to outputs)
            )
            Log.d(TAG, "Model warm-up complete (seqLen=$seqLen)")
        } catch (e: Exception) {
            Log.w(TAG, "Warm-up failed (non-critical)", e)
        }
    }

    /** Get the expected input sequence length from the model. */
    fun getInputLength(): Int {
        return try {
            tflite?.getInputTensor(0)?.shape()?.getOrNull(1) ?: 64
        } catch (e: Exception) {
            64
        }
    }

    private fun loadModelFile(context: Context, modelName: String): ByteBuffer {
        context.assets.open(modelName).use { inputStream ->
            val bytes = inputStream.readBytes()
            val buffer = ByteBuffer.allocateDirect(bytes.size)
            buffer.order(ByteOrder.nativeOrder())
            buffer.put(bytes)
            buffer.rewind()
            return buffer
        }
    }

    private fun softmax(logits: FloatArray): FloatArray {
        val maxLogit = logits.max()
        val exp = FloatArray(logits.size)
        var sum = 0.0f
        for (i in logits.indices) {
            exp[i] = kotlin.math.exp((logits[i] - maxLogit).toDouble()).toFloat()
            sum += exp[i]
        }
        for (i in logits.indices) {
            exp[i] /= sum
        }
        return exp
    }

    fun close() {
        try {
            tflite?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error closing interpreter", e)
        }
        tflite = null
        isLoaded = false
    }
}
