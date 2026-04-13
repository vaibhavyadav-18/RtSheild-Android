package com.example.scamdetector.detection.pipeline

import android.util.Log
import com.example.scamdetector.detection.hybrid.HybridScamDetector
import com.example.scamdetector.detection.stt.VoskSpeechEngine
import com.example.scamdetector.resilience.BatteryOptimizer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/**
 * Streaming detection pipeline orchestrator.
 *
 * Flow: Vosk STT → Text Accumulation → Hybrid Detector → Result
 *
 * Maintains a rolling text window (~30s of speech).
 * Processes partial results with debounce, final results immediately.
 * Adjusts processing cadence based on battery mode.
 * Debounces alerts to prevent spam.
 */
class DetectionPipeline(
    private val sttEngine: VoskSpeechEngine,
    private val detector: HybridScamDetector,
    private val batteryOptimizer: BatteryOptimizer
) {

    companion object {
        private const val TAG = "DetectionPipeline"
        private const val MAX_ROLLING_ENTRIES = 15
        private const val ALERT_DEBOUNCE_MS = 10_000L

        /** Processing intervals by battery mode (ms). */
        private val PROCESS_INTERVALS = mapOf(
            BatteryOptimizer.ListeningMode.FULL to 1500L,
            BatteryOptimizer.ListeningMode.NORMAL to 2000L,
            BatteryOptimizer.ListeningMode.POWER_SAVE to 4000L,
            BatteryOptimizer.ListeningMode.CRITICAL to 5000L
        )
    }

    enum class PipelineStatus { IDLE, INITIALIZING, LISTENING, PROCESSING, ALERT, ERROR }

    data class PipelineState(
        val currentText: String = "",
        val lastResult: HybridScamDetector.DetectionResult? = null,
        val status: PipelineStatus = PipelineStatus.IDLE,
        val sttStatus: String = "",
        val inferenceCount: Int = 0,
        val avgInferenceTimeMs: Long = 0
    )

    private val _state = MutableStateFlow(PipelineState())
    val state: StateFlow<PipelineState> = _state

    private val _alerts = MutableSharedFlow<HybridScamDetector.DetectionResult>(
        replay = 0, extraBufferCapacity = 5
    )
    val alerts: SharedFlow<HybridScamDetector.DetectionResult> = _alerts

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var processingJob: Job? = null

    // Rolling text window
    private val rollingTextEntries = mutableListOf<String>()
    private var lastAlertTime = 0L
    private var lastAlertLevel: HybridScamDetector.ThreatLevel? = null
    private var inferenceCount = 0
    private var totalInferenceTimeMs = 0L
    private var lastProcessTime = 0L

    /** Start the detection pipeline. STT must have model loaded. */
    fun start() {
        if (_state.value.status != PipelineStatus.IDLE) {
            Log.w(TAG, "Pipeline already active")
            return
        }

        _state.value = _state.value.copy(status = PipelineStatus.INITIALIZING)

        // Start STT listening
        if (!sttEngine.startListening()) {
            _state.value = _state.value.copy(
                status = PipelineStatus.ERROR,
                sttStatus = "STT failed to start"
            )
            return
        }

        _state.value = _state.value.copy(
            status = PipelineStatus.LISTENING,
            sttStatus = "Listening..."
        )

        // Collect transcriptions and process them
        processingJob = scope.launch {
            sttEngine.transcriptions.collect { result ->
                when (result) {
                    is VoskSpeechEngine.TranscriptionResult.Partial -> {
                        handlePartialResult(result.text)
                    }
                    is VoskSpeechEngine.TranscriptionResult.Final -> {
                        handleFinalResult(result.text)
                    }
                }
            }
        }

        Log.d(TAG, "Pipeline started")
    }

    /** Stop the pipeline. */
    fun stop() {
        processingJob?.cancel()
        processingJob = null
        sttEngine.stopListening()

        rollingTextEntries.clear()
        lastAlertTime = 0L
        lastAlertLevel = null

        _state.value = PipelineState(status = PipelineStatus.IDLE)
        Log.d(TAG, "Pipeline stopped")
    }

    /** Destroy all resources. */
    fun destroy() {
        stop()
        scope.cancel()
    }

    // ═══════════════════════════════════════
    // Internal processing
    // ═══════════════════════════════════════

    private suspend fun handlePartialResult(text: String) {
        if (text.isBlank()) return

        _state.value = _state.value.copy(
            sttStatus = "Hearing: $text",
            currentText = buildRollingText(text)
        )

        // Debounce partial processing based on battery mode
        val interval = PROCESS_INTERVALS[batteryOptimizer.currentMode.value]
            ?: PROCESS_INTERVALS[BatteryOptimizer.ListeningMode.NORMAL]!!

        val now = System.currentTimeMillis()
        if (now - lastProcessTime < interval) return

        // In POWER_SAVE mode, skip partial result processing
        if (batteryOptimizer.currentMode.value == BatteryOptimizer.ListeningMode.POWER_SAVE) return

        lastProcessTime = now
        processText(buildRollingText(text))
    }

    private suspend fun handleFinalResult(text: String) {
        if (text.isBlank()) return

        // Add to rolling window
        rollingTextEntries.add(text)
        while (rollingTextEntries.size > MAX_ROLLING_ENTRIES) {
            rollingTextEntries.removeAt(0)
        }

        val rollingText = buildRollingText(null)
        _state.value = _state.value.copy(
            sttStatus = "Processing...",
            currentText = rollingText
        )

        processText(rollingText)
    }

    private suspend fun processText(text: String) {
        if (text.isBlank()) return

        _state.value = _state.value.copy(status = PipelineStatus.PROCESSING)

        val result = if (batteryOptimizer.currentMode.value == BatteryOptimizer.ListeningMode.CRITICAL) {
            // Keyword-only detection in critical battery mode
            detector.detectKeywordOnly(text)
        } else {
            detector.detect(text)
        }

        inferenceCount++
        // Track ML inference time from the predictor (accumulated across all inferences)
        totalInferenceTimeMs += detector.lastInferenceTimeMs
        val avgTime = if (inferenceCount > 0) totalInferenceTimeMs / inferenceCount else 0

        _state.value = _state.value.copy(
            status = PipelineStatus.LISTENING,
            lastResult = result,
            inferenceCount = inferenceCount,
            avgInferenceTimeMs = avgTime,
            sttStatus = "Listening..."
        )

        // Check if we should fire an alert
        if (result.isThreat && result.threatLevel >= HybridScamDetector.ThreatLevel.MEDIUM) {
            val now = System.currentTimeMillis()
            val hasEscalated = lastAlertLevel == null || result.threatLevel > lastAlertLevel!!
            
            if (now - lastAlertTime > ALERT_DEBOUNCE_MS || hasEscalated) {
                lastAlertTime = now
                lastAlertLevel = result.threatLevel
                _state.value = _state.value.copy(status = PipelineStatus.ALERT)
                _alerts.emit(result)
                Log.w(TAG, "ALERT: ${result.threatLevel} - ${result.scamType} (score=${result.finalScore}, escalated=$hasEscalated)")
            }
        }
    }

    private fun buildRollingText(currentPartial: String?): String {
        val parts = mutableListOf<String>()
        parts.addAll(rollingTextEntries)
        if (!currentPartial.isNullOrBlank()) {
            parts.add(currentPartial)
        }
        return parts.joinToString(" ")
    }
}
