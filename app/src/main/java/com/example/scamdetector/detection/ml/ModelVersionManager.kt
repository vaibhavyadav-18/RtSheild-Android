package com.example.scamdetector.detection.ml

import android.content.Context
import android.util.Log
import org.json.JSONObject

/**
 * Model versioning system.
 * Reads model_manifest.json from assets for metadata.
 * Supports future hot-swapping of models from internal storage.
 */
class ModelVersionManager(private val context: Context) {

    companion object {
        private const val TAG = "ModelVersionManager"
        private const val MANIFEST_FILE = "model_manifest.json"
    }

    data class ModelInfo(
        val modelName: String = "unknown",
        val version: String = "unknown",
        val inputLength: Int = 64,
        val created: String = "",
        val description: String = ""
    )

    var modelInfo: ModelInfo = ModelInfo()
        private set

    init {
        loadManifest()
    }

    private fun loadManifest() {
        try {
            val json = context.assets.open(MANIFEST_FILE).bufferedReader().readText()
            val obj = JSONObject(json)

            modelInfo = ModelInfo(
                modelName = obj.optString("model_name", "unknown"),
                version = obj.optString("version", "unknown"),
                inputLength = obj.optInt("input_length", 64),
                created = obj.optString("created", ""),
                description = obj.optString("description", "")
            )

            Log.d(TAG, "Model manifest loaded: ${modelInfo.modelName} v${modelInfo.version}")

        } catch (e: Exception) {
            Log.w(TAG, "No model manifest found, using defaults", e)
            modelInfo = ModelInfo()
        }
    }

    /** Get a formatted display string for the settings screen. */
    fun getDisplayString(): String {
        return "${modelInfo.modelName} v${modelInfo.version}"
    }
}
