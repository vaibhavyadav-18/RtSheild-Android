package com.example.scamdetector.service

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.scamdetector.R
import com.example.scamdetector.RtShieldApp
import com.example.scamdetector.data.db.ScanRecord
import com.example.scamdetector.data.repository.ScanRepository
import com.example.scamdetector.detection.hybrid.HybridScamDetector
import com.example.scamdetector.detection.ml.ScamPredictor
import com.example.scamdetector.detection.ml.WordPieceTokenizer
import com.example.scamdetector.detection.pipeline.DetectionPipeline
import com.example.scamdetector.detection.stt.VoskSpeechEngine
import com.example.scamdetector.resilience.BatteryOptimizer
import com.example.scamdetector.resilience.FailsafeManager
import com.example.scamdetector.ui.main.MainActivity
import com.example.scamdetector.ui.overlay.OverlayActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.media.AudioAttributes
import android.media.RingtoneManager

/**
 * Production-grade foreground service for real-time scam detection.
 *
 * Owns: DetectionPipeline, Vosk STT, ML Predictor, CallStateManager,
 *       BatteryOptimizer, FailsafeManager.
 *
 * Lifecycle: START_STICKY for auto-restart, WakeLock during monitoring.
 * Exposes service state via companion StateFlow for UI observation.
 */
class ScamDetectionService : Service() {

    companion object {
        private const val TAG = "ScamDetectionService"
        private const val CHANNEL_ID = "rtshield_service_channel"
        private const val NOTIFICATION_ID = 1
        private const val WAKELOCK_TAG = "RtShield::DetectionWakeLock"

        /** Global service state observable from any component. */
        val serviceState = MutableStateFlow(ServiceState.STOPPED)

        /** The latest pipeline state for UI / debug. */
        val pipelineState = MutableStateFlow(DetectionPipeline.PipelineState())
    }

    enum class ServiceState { STOPPED, STARTING, RUNNING, ERROR }

    private var isInitialized = false

    // Components
    private lateinit var sttEngine: VoskSpeechEngine
    private lateinit var predictor: ScamPredictor
    private lateinit var tokenizer: WordPieceTokenizer
    private lateinit var detector: HybridScamDetector
    private lateinit var pipeline: DetectionPipeline
    private lateinit var callStateManager: CallStateManager
    private lateinit var batteryOptimizer: BatteryOptimizer
    private lateinit var failsafeManager: FailsafeManager
    private lateinit var repository: ScanRepository

    private var wakeLock: PowerManager.WakeLock? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // ═══════════════════════════════════════
    // Service Lifecycle
    // ═══════════════════════════════════════

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "Service created")

        serviceState.value = ServiceState.STARTING

        val app = RtShieldApp.getInstance()
        val prefs = app.preferences
        repository = ScanRepository(app.database.scanHistoryDao())

        // Create notification channel
        createNotificationChannel()

        // Start foreground immediately to avoid ANR
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, createNotification("Initializing..."),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, createNotification("Initializing..."))
        }

        // Acquire partial WakeLock
        acquireWakeLock()

        // Initialize all components
        try {
            failsafeManager = FailsafeManager()
            batteryOptimizer = BatteryOptimizer(this)
            callStateManager = CallStateManager(this)

            // ML components
            tokenizer = WordPieceTokenizer(this)
            predictor = ScamPredictor(this)

            // STT
            sttEngine = VoskSpeechEngine(this)

            // Hybrid detector
            detector = HybridScamDetector(predictor, tokenizer, prefs)

            // Pipeline
            pipeline = DetectionPipeline(sttEngine, detector, batteryOptimizer)

            // Register failsafe callbacks
            registerFailsafeCallbacks()

            // Start battery monitoring
            batteryOptimizer.start()

            // Start call state monitoring
            try {
                callStateManager.start()
            } catch (e: Exception) {
                Log.w(TAG, "Call state monitoring unavailable", e)
            }

            // Initialize Vosk model (async) then start pipeline
            initVoskAndStartPipeline()

            // Collect pipeline state
            collectPipelineState()

            // Collect alerts
            collectAlerts()

            isInitialized = true
            serviceState.value = ServiceState.RUNNING
            Log.d(TAG, "Service fully initialized")

        } catch (e: Exception) {
            Log.e(TAG, "Critical initialization error", e)
            serviceState.value = ServiceState.ERROR
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            Log.d(TAG, "STOP action received from notification")
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        Log.d(TAG, "Service destroying")

        if (isInitialized) {
            try { pipeline.destroy() } catch (e: Exception) { Log.e(TAG, "Pipeline destroy error", e) }
            try { sttEngine.destroy() } catch (e: Exception) { Log.e(TAG, "STT destroy error", e) }
            try { predictor.close() } catch (e: Exception) { Log.e(TAG, "Predictor close error", e) }
            try { callStateManager.stop() } catch (e: Exception) { Log.e(TAG, "CallState stop error", e) }
            try { batteryOptimizer.stop() } catch (e: Exception) { Log.e(TAG, "Battery stop error", e) }
            try { failsafeManager.destroy() } catch (e: Exception) { Log.e(TAG, "Failsafe destroy error", e) }
        }
        releaseWakeLock()

        serviceScope.cancel()
        serviceState.value = ServiceState.STOPPED

        super.onDestroy()
    }

    // ═══════════════════════════════════════
    // Initialization
    // ═══════════════════════════════════════

    private fun initVoskAndStartPipeline() {
        // Observe Vosk model loading state
        serviceScope.launch {
            sttEngine.modelState.collect { state ->
                when (state) {
                    VoskSpeechEngine.ModelState.READY -> {
                        Log.d(TAG, "Vosk model ready — starting pipeline")
                        updateNotification("Monitoring active")
                        pipeline.start()
                        failsafeManager.reportHealthy(FailsafeManager.Component.STT)
                    }
                    VoskSpeechEngine.ModelState.ERROR -> {
                        Log.e(TAG, "Vosk model failed to load")
                        failsafeManager.reportFailure(
                            FailsafeManager.Component.STT,
                            "Vosk model failed to load"
                        )
                    }
                    else -> { /* Loading or not started yet */ }
                }
            }
        }

        // Start loading the model
        sttEngine.initModel()
    }

    private fun collectPipelineState() {
        serviceScope.launch {
            pipeline.state.collect { state ->
                pipelineState.value = state
            }
        }
    }

    private fun collectAlerts() {
        serviceScope.launch {
            pipeline.alerts.collect { result ->
                handleAlert(result)
            }
        }
    }

    private fun registerFailsafeCallbacks() {
        failsafeManager.registerRestartCallback(FailsafeManager.Component.STT) {
            sttEngine.stopListening()
            delay(500)
            sttEngine.startListening()
        }

        failsafeManager.registerRestartCallback(FailsafeManager.Component.PIPELINE) {
            pipeline.stop()
            delay(500)
            pipeline.start()
            true
        }
    }

    // ═══════════════════════════════════════
    // Alert Handling
    // ═══════════════════════════════════════

    private suspend fun handleAlert(result: HybridScamDetector.DetectionResult) {
        Log.w(TAG, "SCAM ALERT: level=${result.threatLevel}, type=${result.scamType}, " +
                "score=${result.finalScore}")

        val prefs = RtShieldApp.getInstance().preferences

        // Save to database
        try {
            repository.insertScan(
                ScanRecord(
                    text = result.text.take(500),
                    probability = result.finalScore,
                    mlScore = result.mlScore,
                    keywordScore = result.keywordScore,
                    contextScore = result.contextScore,
                    isThreat = result.isThreat,
                    threatLevel = result.threatLevel.name,
                    scamType = result.scamType,
                    matchedKeywords = result.matchedKeywords.joinToString(","),
                    timestamp = System.currentTimeMillis()
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save scan record", e)
        }

        // Vibrate if enabled
        if (prefs.vibrationEnabled) {
            vibrateAlert()
        }

        // Play sound if enabled and threat is HIGH or above
        if (prefs.soundEnabled && result.threatLevel >= HybridScamDetector.ThreatLevel.HIGH) {
            playAlertSound()
        }

        // Show overlay for HIGH and CRITICAL threats
        if (result.threatLevel >= HybridScamDetector.ThreatLevel.HIGH) {
            showOverlay(result)
        }

        // Update notification for MEDIUM threats (no overlay)
        if (result.threatLevel == HybridScamDetector.ThreatLevel.MEDIUM) {
            updateNotification("⚠ Suspicious activity detected (${(result.finalScore * 100).toInt()}%)")
        }
    }

    private fun showOverlay(result: HybridScamDetector.DetectionResult) {
        val intent = Intent(this, OverlayActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("confidence", (result.finalScore * 100).toInt())
            putExtra("detected_text", result.text.take(100))
            putExtra("scam_type", result.scamType ?: "unknown")
            putExtra("threat_level", result.threatLevel.name)
            putExtra("keywords", result.matchedKeywords.joinToString(", "))
        }
        startActivity(intent)
    }

    // ═══════════════════════════════════════
    // Haptic + Audio Alerts
    // ═══════════════════════════════════════

    private fun vibrateAlert() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(
                    VibrationEffect.createWaveform(longArrayOf(0, 200, 100, 200, 100, 400), -1)
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                @Suppress("DEPRECATION")
                val v = getSystemService(VIBRATOR_SERVICE) as Vibrator
                v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 200, 100, 200, 100, 400), -1))
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(VIBRATOR_SERVICE) as Vibrator
                @Suppress("DEPRECATION")
                v.vibrate(longArrayOf(0, 200, 100, 200, 100, 400), -1)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Vibration failed", e)
        }
    }

    private fun playAlertSound() {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val ringtone = RingtoneManager.getRingtone(this, uri)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ringtone.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .build()
            }
            ringtone.play()
        } catch (e: Exception) {
            Log.e(TAG, "Alert sound failed", e)
        }
    }

    // ═══════════════════════════════════════
    // Notification
    // ═══════════════════════════════════════

    private fun createNotification(text: String): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, ScamDetectionService::class.java).apply {
                action = "STOP"
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(pendingIntent)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopIntent)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, createNotification(text))
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "RtShield Detection Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows when scam detection is actively monitoring"
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    // ═══════════════════════════════════════
    // WakeLock
    // ═══════════════════════════════════════

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKELOCK_TAG).apply {
                acquire(10 * 60 * 60 * 1000L) // 10 hours max
            }
        } catch (e: Exception) {
            Log.e(TAG, "WakeLock acquire failed", e)
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (e: Exception) {
            Log.e(TAG, "WakeLock release failed", e)
        }
        wakeLock = null
    }
}
