package com.example.scamdetector.resilience

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Adaptive battery optimizer for the detection pipeline.
 *
 * Listening modes based on battery level and charging state:
 *   FULL      → Battery >30% + charging    → Full pipeline, continuous analysis
 *   NORMAL    → Battery >30%               → Normal pipeline, analyze every 2s
 *   POWER_SAVE → Battery 15-30%            → Reduce analysis to every 4s, skip partials
 *   CRITICAL  → Battery <15%               → Keyword-only detection (skip ML)
 */
class BatteryOptimizer(private val context: Context) {

    companion object {
        private const val TAG = "BatteryOptimizer"
    }

    enum class ListeningMode {
        FULL,        // Max performance (charging)
        NORMAL,      // Standard operation
        POWER_SAVE,  // Reduced processing
        CRITICAL     // Keyword-only, no ML
    }

    private val _currentMode = MutableStateFlow(ListeningMode.NORMAL)
    val currentMode: StateFlow<ListeningMode> = _currentMode

    private val _batteryLevel = MutableStateFlow(100)
    val batteryLevel: StateFlow<Int> = _batteryLevel

    private val _isCharging = MutableStateFlow(false)
    val isCharging: StateFlow<Boolean> = _isCharging

    private var isRegistered = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent ?: return
            updateBatteryState(intent)
        }
    }

    /** Start monitoring battery state. */
    fun start() {
        if (isRegistered) return

        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val batteryStatus = context.registerReceiver(batteryReceiver, filter)
        isRegistered = true

        // Process initial state
        if (batteryStatus != null) {
            updateBatteryState(batteryStatus)
        }

        Log.d(TAG, "Battery monitoring started (mode=${_currentMode.value})")
    }

    /** Stop monitoring battery state. */
    fun stop() {
        if (!isRegistered) return

        try {
            context.unregisterReceiver(batteryReceiver)
        } catch (e: Exception) {
            Log.w(TAG, "Error unregistering battery receiver", e)
        }
        isRegistered = false
    }

    /**
     * Request the system to ignore battery optimizations for this app.
     * Returns true if the intent was launched successfully.
     */
    fun requestIgnoreBatteryOptimizations(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false

        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true) {
            Log.d(TAG, "Already ignoring battery optimizations")
            return true
        }

        return try {
            val intent = Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = android.net.Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to request battery optimization exemption", e)
            false
        }
    }

    // ═══════════════════════════════════════
    // Internal
    // ═══════════════════════════════════════

    private fun updateBatteryState(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val batteryPct = if (level >= 0 && scale > 0) (level * 100) / scale else 100

        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL

        _batteryLevel.value = batteryPct
        _isCharging.value = charging

        val previousMode = _currentMode.value
        _currentMode.value = computeMode(batteryPct, charging)

        if (_currentMode.value != previousMode) {
            Log.d(TAG, "Mode changed: $previousMode → ${_currentMode.value} " +
                    "(battery=$batteryPct%, charging=$charging)")
        }
    }

    private fun computeMode(batteryPct: Int, charging: Boolean): ListeningMode {
        return when {
            charging && batteryPct > 30 -> ListeningMode.FULL
            batteryPct > 30 -> ListeningMode.NORMAL
            batteryPct in 15..30 -> ListeningMode.POWER_SAVE
            else -> ListeningMode.CRITICAL
        }
    }
}
