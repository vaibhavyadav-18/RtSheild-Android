package com.example.scamdetector.data.prefs

import android.content.Context
import android.content.SharedPreferences

/**
 * Typed wrapper around SharedPreferences for all app settings.
 * Provides defaults and type-safe access.
 */
class AppPreferences(context: Context) {

    companion object {
        private const val PREFS_NAME = "rtshield_prefs"

        // Detection
        private const val KEY_THRESHOLD = "threshold"
        private const val KEY_SENSITIVITY = "sensitivity_level"
        private const val KEY_DETECTION_MODE = "detection_mode"

        // Alerts
        private const val KEY_SOUND_ENABLED = "sound_enabled"
        private const val KEY_VIBRATION_ENABLED = "vibration_enabled"
        private const val KEY_AUTO_DISMISS_SECONDS = "auto_dismiss_seconds"

        // Service
        private const val KEY_SERVICE_START_TIME = "service_start_time"

        // Model
        private const val KEY_MODEL_VERSION = "model_version"
        private const val KEY_VOSK_MODEL_READY = "vosk_model_ready"

        // Defaults
        const val DEFAULT_THRESHOLD = 0.60f
        const val DEFAULT_SENSITIVITY = 1 // 0=Low, 1=Normal, 2=High, 3=Aggressive
        const val DEFAULT_DETECTION_MODE = "always_on" // "call_only" or "always_on"
        const val DEFAULT_AUTO_DISMISS = 15
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ═══════════════════════════════════════
    // Detection settings
    // ═══════════════════════════════════════

    var threshold: Float
        get() = prefs.getFloat(KEY_THRESHOLD, DEFAULT_THRESHOLD)
        set(value) = prefs.edit().putFloat(KEY_THRESHOLD, value).apply()

    var sensitivityLevel: Int
        get() = prefs.getInt(KEY_SENSITIVITY, DEFAULT_SENSITIVITY)
        set(value) = prefs.edit().putInt(KEY_SENSITIVITY, value).apply()

    var detectionMode: String
        get() = prefs.getString(KEY_DETECTION_MODE, DEFAULT_DETECTION_MODE) ?: DEFAULT_DETECTION_MODE
        set(value) = prefs.edit().putString(KEY_DETECTION_MODE, value).apply()

    // ═══════════════════════════════════════
    // Alert settings
    // ═══════════════════════════════════════

    var soundEnabled: Boolean
        get() = prefs.getBoolean(KEY_SOUND_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_SOUND_ENABLED, value).apply()

    var vibrationEnabled: Boolean
        get() = prefs.getBoolean(KEY_VIBRATION_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_VIBRATION_ENABLED, value).apply()

    var autoDismissSeconds: Int
        get() = prefs.getInt(KEY_AUTO_DISMISS_SECONDS, DEFAULT_AUTO_DISMISS)
        set(value) = prefs.edit().putInt(KEY_AUTO_DISMISS_SECONDS, value).apply()

    // ═══════════════════════════════════════
    // Service state
    // ═══════════════════════════════════════

    var serviceStartTime: Long
        get() = prefs.getLong(KEY_SERVICE_START_TIME, 0L)
        set(value) = prefs.edit().putLong(KEY_SERVICE_START_TIME, value).apply()

    // ═══════════════════════════════════════
    // Model info
    // ═══════════════════════════════════════

    var modelVersion: String
        get() = prefs.getString(KEY_MODEL_VERSION, "unknown") ?: "unknown"
        set(value) = prefs.edit().putString(KEY_MODEL_VERSION, value).apply()

    var voskModelReady: Boolean
        get() = prefs.getBoolean(KEY_VOSK_MODEL_READY, false)
        set(value) = prefs.edit().putBoolean(KEY_VOSK_MODEL_READY, value).apply()

    /**
     * Returns the threshold bands based on the current sensitivity level.
     * Each band represents: [logOnly, notificationOnly, overlayAlert, criticalAlert]
     */
    fun getThresholdBands(): FloatArray {
        return when (sensitivityLevel) {
            0 -> floatArrayOf(0.55f, 0.70f, 0.85f, 0.95f)  // Low sensitivity
            1 -> floatArrayOf(0.40f, 0.55f, 0.75f, 0.90f)  // Normal
            2 -> floatArrayOf(0.30f, 0.45f, 0.65f, 0.80f)  // High
            3 -> floatArrayOf(0.20f, 0.35f, 0.55f, 0.70f)  // Aggressive
            else -> floatArrayOf(0.40f, 0.55f, 0.75f, 0.90f)
        }
    }
}
