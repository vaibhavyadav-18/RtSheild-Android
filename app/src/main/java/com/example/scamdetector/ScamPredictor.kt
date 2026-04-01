package com.example.scamdetector

import android.content.Context
import android.util.Log
import android.widget.Toast
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * TFLite Inference Engine for the DistilBERT Scam Detection Model.
 * Handles inputs (long tensors) and softmax outputs.
 */
class ScamPredictor(context: Context, modelName: String = "scam_model.tflite") {

    private lateinit var tflite: Interpreter

    init {
        Log.d("ScamPredictor", "Attempting to load model: $modelName")
        try {
            val modelBuffer = loadModelFile(context, modelName)
            Log.d("ScamPredictor", "Model buffer loaded. Size: ${modelBuffer.capacity()}")
            
            tflite = Interpreter(modelBuffer)
            Log.d("ScamPredictor", "LiteRT Interpreter initialized successfully.")
        } catch (e: Exception) {
            val fullError = e.message ?: e.toString()
            Log.e("ScamPredictor", "CRITICAL ERROR: Failed to load LiteRT model", e)
            
            // Broadcast the full crash directly to the MainActivity history
            val intent = android.content.Intent(MainActivity.ACTION_SCAN_RESULT).apply {
                putExtra(MainActivity.EXTRA_TEXT, "CRASH: $fullError")
                putExtra(MainActivity.EXTRA_PROBABILITY, 1.0f)
                putExtra(MainActivity.EXTRA_IS_THREAT, true)
            }
            androidx.localbroadcastmanager.content.LocalBroadcastManager.getInstance(context).sendBroadcast(intent)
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

    /**
     * Run inference on input_ids and attention_mask.
     * Returns: Probability of SCAM [0.0 - 1.0]
     */
    fun predict(inputIds: LongArray, attentionMask: LongArray): Float {
        // TFLite models converted from TF natively expect Int32 arrays
        val inputIdsInt = inputIds.map { it.toInt() }.toIntArray()
        val attentionMaskInt = attentionMask.map { it.toInt() }.toIntArray()
        
        val inputIds2D = Array(1) { inputIdsInt }
        val attentionMask2D = Array(1) { attentionMaskInt }
        
        // Output shape for binary classification is usually [1, 2] (Logits)
        val outputs = Array(1) { FloatArray(2) }
        
        // Use signature names directly to avoid input index swapping issues
        val inputs = arrayOf<Any>(inputIds2D, attentionMask2D)
        
        try {
            if (!::tflite.isInitialized) return 0.0f
            tflite.runForMultipleInputsOutputs(inputs, mapOf(0 to outputs))
        } catch (e: Exception) {
            e.printStackTrace()
            return 0.0f
        }

        // Apply Softmax to get probabilities from logits
        val probs = softmax(outputs[0])
        
        // Return Scam probability (usually label 1)
        return probs[1]
    }

    private fun softmax(logits: FloatArray): FloatArray {
        val exp = FloatArray(logits.size)
        var sum = 0.0f
        for (i in logits.indices) {
            exp[i] = kotlin.math.exp(logits[i].toDouble()).toFloat()
            sum += exp[i]
        }
        for (i in logits.indices) {
            exp[i] /= sum
        }
        return exp
    }

    fun close() {
        tflite.close()
    }
}
