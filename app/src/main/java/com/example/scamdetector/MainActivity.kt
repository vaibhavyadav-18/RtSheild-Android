package com.example.scamdetector

import android.Manifest
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    companion object {
        const val ACTION_SCAN_RESULT = "com.example.scamdetector.SCAN_RESULT"
        const val EXTRA_TEXT = "extra_text"
        const val EXTRA_PROBABILITY = "extra_probability"
        const val EXTRA_IS_THREAT = "extra_is_threat"
        const val PREFS_NAME = "scam_detector_prefs"
        const val KEY_HISTORY = "scan_history"
        const val KEY_SCAN_COUNT = "scan_count"
        const val KEY_THREAT_COUNT = "threat_count"
        const val KEY_SERVICE_START_TIME = "service_start_time"
        const val MAX_HISTORY = 50
    }

    private val PERMISSIONS = arrayOf(
        Manifest.permission.RECORD_AUDIO,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            Manifest.permission.POST_NOTIFICATIONS else null
    ).filterNotNull().toTypedArray()

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        checkAllPermissions()
    }

    private lateinit var prefs: SharedPreferences
    private var isServiceActive = false
    private var pulseAnimator: AnimatorSet? = null
    private val uptimeHandler = Handler(Looper.getMainLooper())
    private var uptimeRunnable: Runnable? = null

    // Views
    private lateinit var tvTitle: TextView
    private lateinit var tvSubtitle: TextView
    private lateinit var ivShield: ImageView
    private lateinit var ivScanRing: ImageView
    private lateinit var btnToggle: Button
    private lateinit var tvStatScans: TextView
    private lateinit var tvStatThreats: TextView
    private lateinit var tvStatUptime: TextView
    private lateinit var layoutHistory: LinearLayout
    private lateinit var tvEmptyHistory: TextView

    private val scanResultReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent ?: return
            val text = intent.getStringExtra(EXTRA_TEXT) ?: return
            val probability = intent.getFloatExtra(EXTRA_PROBABILITY, 0f)
            val isThreat = intent.getBooleanExtra(EXTRA_IS_THREAT, false)
            addHistoryEntry(text, probability, isThreat)
            refreshStats()
            refreshHistory()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Global crash logger
        val oldHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            Log.e("CRASH_LOGGER", "Fatal Error", throwable)
            oldHandler?.uncaughtException(thread, throwable)
        }

        setContentView(R.layout.activity_main)
        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)

        bindViews()
        setupClickListeners()
        refreshStats()
        refreshHistory()
    }

    override fun onResume() {
        super.onResume()
        isServiceActive = isServiceRunning()
        updateUI(isServiceActive)

        LocalBroadcastManager.getInstance(this)
            .registerReceiver(scanResultReceiver, IntentFilter(ACTION_SCAN_RESULT))

        if (isServiceActive) startUptimeTimer()
    }

    override fun onPause() {
        super.onPause()
        LocalBroadcastManager.getInstance(this)
            .unregisterReceiver(scanResultReceiver)
        stopUptimeTimer()
    }

    private fun bindViews() {
        tvTitle = findViewById(R.id.tvTitle)
        tvSubtitle = findViewById(R.id.tvSubtitle)
        ivShield = findViewById(R.id.ivShield)
        ivScanRing = findViewById(R.id.ivScanRing)
        btnToggle = findViewById(R.id.btnStartService)
        tvStatScans = findViewById(R.id.tvStatScansCount)
        tvStatThreats = findViewById(R.id.tvStatThreatsCount)
        tvStatUptime = findViewById(R.id.tvStatUptimeCount)
        layoutHistory = findViewById(R.id.layoutHistory)
        tvEmptyHistory = findViewById(R.id.tvEmptyHistory)
    }

    private fun setupClickListeners() {
        btnToggle.setOnClickListener {
            if (isServiceActive) {
                stopScamService()
                isServiceActive = false
                updateUI(false)
            } else {
                if (checkAllPermissions()) {
                    startScamService()
                    isServiceActive = true
                    updateUI(true)
                }
            }
        }
    }

    // ═══════════════════════════════════════
    //  UI State Management
    // ═══════════════════════════════════════

    private fun updateUI(active: Boolean) {
        if (active) {
            tvTitle.text = getString(R.string.shield_active)
            tvSubtitle.text = getString(R.string.status_monitoring)
            ivShield.setColorFilter(Color.parseColor("#00E676"))
            btnToggle.text = getString(R.string.deactivate_shield)
            btnToggle.setBackgroundResource(R.drawable.btn_deactivate_bg)
            btnToggle.setTextColor(Color.WHITE)
            startPulseAnimation()
            startUptimeTimer()
        } else {
            tvTitle.text = getString(R.string.shield_inactive)
            tvSubtitle.text = getString(R.string.status_ready)
            ivShield.setColorFilter(Color.parseColor("#607D8B"))
            btnToggle.text = getString(R.string.activate_shield)
            btnToggle.setBackgroundResource(R.drawable.btn_activate_bg)
            btnToggle.setTextColor(Color.parseColor("#0D1B2A"))
            stopPulseAnimation()
            stopUptimeTimer()
            tvStatUptime.text = "--"
        }
    }

    // ═══════════════════════════════════════
    //  Animations
    // ═══════════════════════════════════════

    private fun startPulseAnimation() {
        stopPulseAnimation()

        ivScanRing.alpha = 1f
        val scaleX = ObjectAnimator.ofFloat(ivScanRing, View.SCALE_X, 0.8f, 1.3f)
        val scaleY = ObjectAnimator.ofFloat(ivScanRing, View.SCALE_Y, 0.8f, 1.3f)
        val alpha = ObjectAnimator.ofFloat(ivScanRing, View.ALPHA, 0.8f, 0f)

        pulseAnimator = AnimatorSet().apply {
            playTogether(scaleX, scaleY, alpha)
            duration = 1500
            interpolator = AccelerateDecelerateInterpolator()
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (isServiceActive) {
                        ivScanRing.scaleX = 0.8f
                        ivScanRing.scaleY = 0.8f
                        ivScanRing.alpha = 0.8f
                        start()
                    }
                }
            })
            start()
        }

        // Shield breathing animation
        val shieldScale = ObjectAnimator.ofFloat(ivShield, View.SCALE_X, 1f, 1.05f).apply {
            duration = 1200
            repeatMode = ObjectAnimator.REVERSE
            repeatCount = ObjectAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        val shieldScaleY = ObjectAnimator.ofFloat(ivShield, View.SCALE_Y, 1f, 1.05f).apply {
            duration = 1200
            repeatMode = ObjectAnimator.REVERSE
            repeatCount = ObjectAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        shieldScale.start()
        shieldScaleY.start()
    }

    private fun stopPulseAnimation() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        ivScanRing.alpha = 0f
        ivShield.clearAnimation()
        ivShield.animate().scaleX(1f).scaleY(1f).setDuration(300).start()
    }

    // ═══════════════════════════════════════
    //  Uptime Timer
    // ═══════════════════════════════════════

    private fun startUptimeTimer() {
        stopUptimeTimer()
        val startTime = prefs.getLong(KEY_SERVICE_START_TIME, System.currentTimeMillis())
        uptimeRunnable = object : Runnable {
            override fun run() {
                val elapsed = System.currentTimeMillis() - startTime
                tvStatUptime.text = formatUptime(elapsed)
                uptimeHandler.postDelayed(this, 1000)
            }
        }
        uptimeHandler.post(uptimeRunnable!!)
    }

    private fun stopUptimeTimer() {
        uptimeRunnable?.let { uptimeHandler.removeCallbacks(it) }
        uptimeRunnable = null
    }

    private fun formatUptime(ms: Long): String {
        val totalSec = ms / 1000
        val hours = totalSec / 3600
        val mins = (totalSec % 3600) / 60
        val secs = totalSec % 60
        return if (hours > 0) String.format("%dh %02dm", hours, mins)
        else String.format("%dm %02ds", mins, secs)
    }

    // ═══════════════════════════════════════
    //  Stats & History
    // ═══════════════════════════════════════

    private fun refreshStats() {
        tvStatScans.text = prefs.getInt(KEY_SCAN_COUNT, 0).toString()
        tvStatThreats.text = prefs.getInt(KEY_THREAT_COUNT, 0).toString()
    }

    private fun addHistoryEntry(text: String, probability: Float, isThreat: Boolean) {
        try {
            val history = getHistory()
            val entry = JSONObject().apply {
                put("text", text)
                put("prob", probability)
                put("threat", isThreat)
                put("time", System.currentTimeMillis())
            }
            history.put(entry)

            // Trim to max
            while (history.length() > MAX_HISTORY) {
                history.remove(0)
            }

            prefs.edit().putString(KEY_HISTORY, history.toString()).apply()
        } catch (e: Exception) {
            Log.e("MainActivity", "Error saving history", e)
        }
    }

    private fun getHistory(): JSONArray {
        return try {
            JSONArray(prefs.getString(KEY_HISTORY, "[]"))
        } catch (e: Exception) {
            JSONArray()
        }
    }

    private fun refreshHistory() {
        val history = getHistory()
        layoutHistory.removeAllViews()

        if (history.length() == 0) {
            tvEmptyHistory.visibility = View.VISIBLE
            layoutHistory.addView(tvEmptyHistory)
            return
        }

        tvEmptyHistory.visibility = View.GONE

        // Show last 10, newest first
        val count = minOf(history.length(), 10)
        for (i in (history.length() - count) until history.length()) {
            val entry = history.getJSONObject(history.length() - 1 - (i - (history.length() - count)))
            val itemView = createHistoryItemView(entry)
            layoutHistory.addView(itemView)
        }
    }

    private fun createHistoryItemView(entry: JSONObject): View {
        val isThreat = entry.optBoolean("threat", false)
        val text = entry.optString("text", "Unknown")
        val prob = entry.optDouble("prob", 0.0)
        val time = entry.optLong("time", 0L)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.history_item_bg)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }

        // Icon
        val icon = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
            setImageResource(if (isThreat) R.drawable.ic_threat else R.drawable.ic_safe)
        }
        container.addView(icon)

        // Text column
        val textColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(12)
            }
        }

        val tvSnippet = TextView(this).apply {
            this.text = text
            setTextColor(Color.WHITE)
            textSize = 13f
            // Removed maxLines to allow full crash log visibility
        }
        textColumn.addView(tvSnippet)

        val timeStr = formatTimestamp(time)
        val tvMeta = TextView(this).apply {
            this.text = "${String.format("%.0f%%", prob * 100)} · $timeStr"
            setTextColor(Color.parseColor("#607D8B"))
            textSize = 11f
        }
        textColumn.addView(tvMeta)
        container.addView(textColumn)

        // Verdict badge
        val badge = TextView(this).apply {
            this.text = if (isThreat) getString(R.string.verdict_threat) else getString(R.string.verdict_safe)
            setTextColor(if (isThreat) Color.parseColor("#FF5252") else Color.parseColor("#00E676"))
            textSize = 11f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        container.addView(badge)

        return container
    }

    private fun formatTimestamp(time: Long): String {
        if (time == 0L) return ""
        val diff = System.currentTimeMillis() - time
        return when {
            diff < 60_000 -> "just now"
            diff < 3_600_000 -> "${diff / 60_000}m ago"
            diff < 86_400_000 -> "${diff / 3_600_000}h ago"
            else -> "${diff / 86_400_000}d ago"
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    // ═══════════════════════════════════════
    //  Permissions
    // ═══════════════════════════════════════

    private fun checkAllPermissions(): Boolean {
        val needsPermissions = PERMISSIONS.any {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (needsPermissions) {
            requestPermissions(PERMISSIONS, 101)
            return false
        }

        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            overlayPermissionLauncher.launch(intent)
            Toast.makeText(this, getString(R.string.toast_overlay_perm), Toast.LENGTH_LONG).show()
            return false
        }

        return true
    }

    // ═══════════════════════════════════════
    //  Service Control
    // ═══════════════════════════════════════

    private fun startScamService() {
        prefs.edit().putLong(KEY_SERVICE_START_TIME, System.currentTimeMillis()).apply()
        val intent = Intent(this, ScamDetectionService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        Toast.makeText(this, getString(R.string.toast_activated), Toast.LENGTH_SHORT).show()
    }

    private fun stopScamService() {
        stopService(Intent(this, ScamDetectionService::class.java))
        Toast.makeText(this, getString(R.string.toast_deactivated), Toast.LENGTH_SHORT).show()
    }

    @Suppress("DEPRECATION")
    private fun isServiceRunning(): Boolean {
        val manager = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        for (service in manager.getRunningServices(Int.MAX_VALUE)) {
            if (ScamDetectionService::class.java.name == service.service.className) {
                return true
            }
        }
        return false
    }

    override fun onRequestPermissionsResult(rc: Int, p: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(rc, p, results)
        if (results.all { it == PackageManager.PERMISSION_GRANTED }) {
            checkAllPermissions()
        }
    }
}
