package com.example.scamdetector.ui.main

import android.Manifest
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.example.scamdetector.R
import com.example.scamdetector.RtShieldApp
import com.example.scamdetector.data.db.ScanRecord
import com.example.scamdetector.service.ScamDetectionService
import com.example.scamdetector.ui.debug.DebugDashboardActivity
import com.example.scamdetector.ui.settings.SettingsActivity
import com.example.scamdetector.util.dpToPx
import com.example.scamdetector.util.formatRelativeTime
import com.example.scamdetector.util.formatUptime
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Main dashboard activity — MVVM architecture.
 * Observes ViewModel StateFlows for reactive UI updates.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var viewModel: MainViewModel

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

    private var isServiceActive = false
    private var pulseAnimator: AnimatorSet? = null
    private val uptimeHandler = Handler(Looper.getMainLooper())
    private var uptimeRunnable: Runnable? = null

    private val PERMISSIONS = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
        add(Manifest.permission.READ_PHONE_STATE)
    }.toTypedArray()

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { checkAllPermissions() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        viewModel = ViewModelProvider(this)[MainViewModel::class.java]

        bindViews()
        setupClickListeners()
        observeViewModel()
    }

    override fun onResume() {
        super.onResume()
        val state = ScamDetectionService.serviceState.value
        isServiceActive = state == ScamDetectionService.ServiceState.RUNNING
                || state == ScamDetectionService.ServiceState.STARTING
        updateUI(isServiceActive)
        if (isServiceActive) startUptimeTimer()
    }

    override fun onPause() {
        super.onPause()
        stopUptimeTimer()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopPulseAnimation()
        pulseAnimator?.cancel()
        pulseAnimator = null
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

        // Settings button
        findViewById<View>(R.id.btnSettings)?.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        // Debug dashboard: long-press app title
        findViewById<View>(R.id.tvAppTitle)?.setOnLongClickListener {
            startActivity(Intent(this, DebugDashboardActivity::class.java))
            true
        }
    }

    // ═══════════════════════════════════════
    // ViewModel Observation
    // ═══════════════════════════════════════

    private fun observeViewModel() {
        // Scan history
        lifecycleScope.launch {
            viewModel.scanHistory.collectLatest { records ->
                refreshHistory(records)
            }
        }

        // Stats
        lifecycleScope.launch {
            viewModel.totalScans.collectLatest { count ->
                tvStatScans.text = count.toString()
            }
        }

        lifecycleScope.launch {
            viewModel.totalThreats.collectLatest { count ->
                tvStatThreats.text = count.toString()
            }
        }

        // Service state
        lifecycleScope.launch {
            viewModel.serviceState.collectLatest { state ->
                val active = state == ScamDetectionService.ServiceState.RUNNING
                        || state == ScamDetectionService.ServiceState.STARTING
                if (active != isServiceActive) {
                    isServiceActive = active
                    updateUI(active)
                }
            }
        }
    }

    // ═══════════════════════════════════════
    // UI State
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
    // History rendering
    // ═══════════════════════════════════════

    private fun refreshHistory(records: List<ScanRecord>) {
        layoutHistory.removeAllViews()

        if (records.isEmpty()) {
            tvEmptyHistory.visibility = View.VISIBLE
            layoutHistory.addView(tvEmptyHistory)
            return
        }

        tvEmptyHistory.visibility = View.GONE

        // Show last 10 records
        records.take(10).forEach { record ->
            layoutHistory.addView(createHistoryItemView(record))
        }
    }

    private fun createHistoryItemView(record: ScanRecord): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.history_item_bg)
            setPadding(dpToPx(14), dpToPx(12), dpToPx(14), dpToPx(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dpToPx(8) }
        }

        // Icon
        val icon = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dpToPx(28), dpToPx(28))
            setImageResource(if (record.isThreat) R.drawable.ic_threat else R.drawable.ic_safe)
        }
        container.addView(icon)

        // Text column
        val textColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dpToPx(12)
            }
        }

        val tvSnippet = TextView(this).apply {
            text = record.text.take(80)
            setTextColor(Color.WHITE)
            textSize = 13f
            maxLines = 2
        }
        textColumn.addView(tvSnippet)

        val metaText = buildString {
            append(String.format("%.0f%%", record.probability * 100))
            if (!record.scamType.isNullOrBlank()) {
                append(" · ${record.scamType}")
            }
            append(" · ${formatRelativeTime(record.timestamp)}")
        }
        val tvMeta = TextView(this).apply {
            text = metaText
            setTextColor(Color.parseColor("#607D8B"))
            textSize = 11f
        }
        textColumn.addView(tvMeta)
        container.addView(textColumn)

        // Verdict badge
        val badge = TextView(this).apply {
            text = if (record.isThreat) record.threatLevel else getString(R.string.verdict_safe)
            setTextColor(
                if (record.isThreat) Color.parseColor("#FF5252")
                else Color.parseColor("#00E676")
            )
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
        }
        container.addView(badge)

        return container
    }

    // ═══════════════════════════════════════
    // Animations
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

        ObjectAnimator.ofFloat(ivShield, View.SCALE_X, 1f, 1.05f).apply {
            duration = 1200; repeatMode = ObjectAnimator.REVERSE
            repeatCount = ObjectAnimator.INFINITE; start()
        }
        ObjectAnimator.ofFloat(ivShield, View.SCALE_Y, 1f, 1.05f).apply {
            duration = 1200; repeatMode = ObjectAnimator.REVERSE
            repeatCount = ObjectAnimator.INFINITE; start()
        }
    }

    private fun stopPulseAnimation() {
        pulseAnimator?.cancel(); pulseAnimator = null
        ivScanRing.alpha = 0f
        ivShield.clearAnimation()
        ivShield.animate().scaleX(1f).scaleY(1f).setDuration(300).start()
    }

    // ═══════════════════════════════════════
    // Uptime Timer
    // ═══════════════════════════════════════

    private fun startUptimeTimer() {
        stopUptimeTimer()
        val prefs = RtShieldApp.getInstance().preferences
        val startTime = prefs.serviceStartTime.takeIf { it > 0 } ?: System.currentTimeMillis()
        uptimeRunnable = object : Runnable {
            override fun run() {
                tvStatUptime.text = formatUptime(System.currentTimeMillis() - startTime)
                uptimeHandler.postDelayed(this, 1000)
            }
        }
        uptimeHandler.post(uptimeRunnable!!)
    }

    private fun stopUptimeTimer() {
        uptimeRunnable?.let { uptimeHandler.removeCallbacks(it) }
        uptimeRunnable = null
    }

    // ═══════════════════════════════════════
    // Permissions
    // ═══════════════════════════════════════

    private fun checkAllPermissions(): Boolean {
        val needed = PERMISSIONS.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (needed.isNotEmpty()) {
            requestPermissions(needed.toTypedArray(), 101)
            return false
        }
        if (!Settings.canDrawOverlays(this)) {
            overlayPermissionLauncher.launch(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
            Toast.makeText(this, getString(R.string.toast_overlay_perm), Toast.LENGTH_LONG).show()
            return false
        }
        return true
    }

    override fun onRequestPermissionsResult(rc: Int, p: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(rc, p, results)
        if (results.isNotEmpty() && results.all { it == PackageManager.PERMISSION_GRANTED }) {
            checkAllPermissions()
        }
    }

    // ═══════════════════════════════════════
    // Service Control
    // ═══════════════════════════════════════

    private fun startScamService() {
        RtShieldApp.getInstance().preferences.serviceStartTime = System.currentTimeMillis()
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
}
