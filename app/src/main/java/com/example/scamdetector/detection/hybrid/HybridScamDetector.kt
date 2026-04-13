package com.example.scamdetector.detection.hybrid

import com.example.scamdetector.data.prefs.AppPreferences
import com.example.scamdetector.detection.ml.ScamPredictor
import com.example.scamdetector.detection.ml.WordPieceTokenizer

/**
 * Hybrid scam detection engine combining ML, keyword, and context scoring.
 *
 * Formula: FinalScore = (ML × 0.7) + (Keyword × 0.2) + (Context × 0.1)
 *
 * Multi-threshold system:
 *   LOW     → Log only
 *   MEDIUM  → Notification
 *   HIGH    → Overlay alert + vibration
 *   CRITICAL → Overlay + sound + persistent
 */
class HybridScamDetector(
    private val predictor: ScamPredictor,
    private val tokenizer: WordPieceTokenizer,
    private val preferences: AppPreferences
) {

    companion object {
        private const val ML_WEIGHT = 0.7f
        private const val KEYWORD_WEIGHT = 0.2f
        private const val CONTEXT_WEIGHT = 0.1f
    }

    val lastInferenceTimeMs: Long
        get() = predictor.lastInferenceTimeMs

    enum class ThreatLevel {
        NONE,     // Below all thresholds
        LOW,      // Log only
        MEDIUM,   // Subtle notification
        HIGH,     // Overlay + vibration
        CRITICAL  // Overlay + sound + persistent
    }

    data class DetectionResult(
        val finalScore: Float,
        val mlScore: Float,
        val keywordScore: Float,
        val contextScore: Float,
        val isThreat: Boolean,
        val threatLevel: ThreatLevel,
        val scamType: String?,
        val matchedKeywords: List<String>,
        val contextFlags: Set<ContextAnalyzer.ContextFlag>,
        val text: String
    )

    private val keywordEngine = KeywordEngine()
    private val contextAnalyzer = ContextAnalyzer()

    /**
     * Run full hybrid detection on the given text.
     * Runs ML inference + keyword matching + context analysis.
     */
    suspend fun detect(text: String): DetectionResult {
        // 1. ML Prediction
        val (inputIds, attentionMask) = tokenizer.encode(text)
        val mlScore = if (predictor.isLoaded) {
            predictor.predict(inputIds, attentionMask)
        } else {
            0f
        }

        // 2. Keyword Analysis
        val keywordResult = keywordEngine.analyze(text)

        // 3. Context Analysis
        val contextResult = contextAnalyzer.analyze(text)

        // 4. Compute final hybrid score
        val finalScore = (mlScore * ML_WEIGHT) +
                (keywordResult.score * KEYWORD_WEIGHT) +
                (contextResult.score * CONTEXT_WEIGHT)

        // 5. Determine threat level using multi-threshold system
        val bands = preferences.getThresholdBands()
        val threatLevel = when {
            finalScore >= bands[3] -> ThreatLevel.CRITICAL
            finalScore >= bands[2] -> ThreatLevel.HIGH
            finalScore >= bands[1] -> ThreatLevel.MEDIUM
            finalScore >= bands[0] -> ThreatLevel.LOW
            else -> ThreatLevel.NONE
        }

        val isThreat = threatLevel >= ThreatLevel.MEDIUM

        return DetectionResult(
            finalScore = finalScore.coerceIn(0f, 1f),
            mlScore = mlScore,
            keywordScore = keywordResult.score,
            contextScore = contextResult.score,
            isThreat = isThreat,
            threatLevel = threatLevel,
            scamType = keywordResult.detectedCategory,
            matchedKeywords = keywordResult.matchedKeywords,
            contextFlags = contextResult.flags,
            text = text
        )
    }

    /**
     * Lightweight keyword-only detection (for CRITICAL battery mode).
     * Skips ML inference entirely.
     */
    fun detectKeywordOnly(text: String): DetectionResult {
        val keywordResult = keywordEngine.analyze(text)
        val contextResult = contextAnalyzer.analyze(text)

        val score = (keywordResult.score * 0.7f) + (contextResult.score * 0.3f)
        val bands = preferences.getThresholdBands()

        val threatLevel = when {
            score >= bands[3] -> ThreatLevel.CRITICAL
            score >= bands[2] -> ThreatLevel.HIGH
            score >= bands[1] -> ThreatLevel.MEDIUM
            score >= bands[0] -> ThreatLevel.LOW
            else -> ThreatLevel.NONE
        }

        return DetectionResult(
            finalScore = score.coerceIn(0f, 1f),
            mlScore = 0f,
            keywordScore = keywordResult.score,
            contextScore = contextResult.score,
            isThreat = threatLevel >= ThreatLevel.MEDIUM,
            threatLevel = threatLevel,
            scamType = keywordResult.detectedCategory,
            matchedKeywords = keywordResult.matchedKeywords,
            contextFlags = contextResult.flags,
            text = text
        )
    }
}
