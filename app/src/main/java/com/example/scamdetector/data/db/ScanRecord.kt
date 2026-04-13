package com.example.scamdetector.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Room entity representing a single scan result.
 * Stores ML, keyword, and context sub-scores for debugging and analytics.
 */
@Entity(tableName = "scan_history")
data class ScanRecord(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    /** The transcribed text that was analyzed. */
    val text: String,

    /** Final hybrid probability score [0.0 - 1.0]. */
    val probability: Float,

    /** ML model sub-score [0.0 - 1.0]. */
    val mlScore: Float = 0f,

    /** Keyword engine sub-score [0.0 - 1.0]. */
    val keywordScore: Float = 0f,

    /** Context analyzer sub-score [0.0 - 1.0]. */
    val contextScore: Float = 0f,

    /** Whether the final score exceeded the threat threshold. */
    val isThreat: Boolean,

    /** Threat severity level: NONE, LOW, MEDIUM, HIGH, CRITICAL. */
    val threatLevel: String = "NONE",

    /** Detected scam category: banking, tech_support, upi_kyc, lottery, government, etc. */
    val scamType: String? = null,

    /** Comma-separated list of matched keywords. */
    val matchedKeywords: String? = null,

    /** Epoch timestamp of the scan. */
    val timestamp: Long = System.currentTimeMillis()
)
