package com.example.scamdetector.ui.debug

import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.scamdetector.R
import com.example.scamdetector.service.ScamDetectionService
import com.example.scamdetector.detection.pipeline.DetectionPipeline

/**
 * Debug dashboard for live pipeline monitoring.
 * Shows real-time STT, ML, audio, and pipeline status.
 * Auto-refreshes every 500ms.
 *
 * Accessible via long-press on the main app title.
 */
class DebugDashboardActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private var refreshRunnable: Runnable? = null

    private lateinit var tvServiceState: TextView
    private lateinit var tvPipelineStatus: TextView
    private lateinit var tvSttStatus: TextView
    private lateinit var tvCurrentText: TextView
    private lateinit var tvInferenceCount: TextView
    private lateinit var tvAvgInference: TextView

    private lateinit var tvMlScore: TextView
    private lateinit var tvKeywordScore: TextView
    private lateinit var tvContextScore: TextView
    private lateinit var tvFinalScore: TextView

    private lateinit var pbMlScore: ProgressBar
    private lateinit var pbKeywordScore: ProgressBar
    private lateinit var pbContextScore: ProgressBar
    private lateinit var pbFinalScore: ProgressBar

    private lateinit var tvLastThreatLevel: TextView
    private lateinit var tvLastScamType: TextView
    private lateinit var tvLastKeywords: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_debug)

        findViewById<ImageView>(R.id.btnBackDebug).setOnClickListener { finish() }

        bindViews()
        startRefreshLoop()
    }

    override fun onDestroy() {
        refreshRunnable?.let { handler.removeCallbacks(it) }
        super.onDestroy()
    }

    private fun bindViews() {
        tvServiceState = findViewById(R.id.tvDbgServiceState)
        tvPipelineStatus = findViewById(R.id.tvDbgPipelineStatus)
        tvSttStatus = findViewById(R.id.tvDbgSttStatus)
        tvCurrentText = findViewById(R.id.tvDbgCurrentText)
        tvInferenceCount = findViewById(R.id.tvDbgInferenceCount)
        tvAvgInference = findViewById(R.id.tvDbgAvgInference)

        tvMlScore = findViewById(R.id.tvDbgMlScore)
        tvKeywordScore = findViewById(R.id.tvDbgKeywordScore)
        tvContextScore = findViewById(R.id.tvDbgContextScore)
        tvFinalScore = findViewById(R.id.tvDbgFinalScore)

        pbMlScore = findViewById(R.id.pbMlScore)
        pbKeywordScore = findViewById(R.id.pbKeywordScore)
        pbContextScore = findViewById(R.id.pbContextScore)
        pbFinalScore = findViewById(R.id.pbFinalScore)

        tvLastThreatLevel = findViewById(R.id.tvDbgThreatLevel)
        tvLastScamType = findViewById(R.id.tvDbgScamType)
        tvLastKeywords = findViewById(R.id.tvDbgKeywords)
    }

    private fun startRefreshLoop() {
        refreshRunnable = object : Runnable {
            override fun run() {
                refreshDashboard()
                handler.postDelayed(this, 500)
            }
        }
        handler.post(refreshRunnable!!)
    }

    private fun refreshDashboard() {
        val svcState = ScamDetectionService.serviceState.value
        tvServiceState.text = svcState.name
        tvServiceState.setTextColor(when (svcState) {
            ScamDetectionService.ServiceState.RUNNING -> Color.parseColor("#00E676")
            ScamDetectionService.ServiceState.ERROR -> Color.parseColor("#FF5252")
            else -> Color.parseColor("#607D8B")
        })

        val state = ScamDetectionService.pipelineState.value
        tvPipelineStatus.text = state.status.name
        tvSttStatus.text = state.sttStatus.ifBlank { "—" }
        tvCurrentText.text = state.currentText.takeLast(200).ifBlank { "No text" }
        tvInferenceCount.text = state.inferenceCount.toString()
        tvAvgInference.text = "${state.avgInferenceTimeMs}ms"

        val result = state.lastResult
        if (result != null) {
            updateScoreBar(tvMlScore, pbMlScore, result.mlScore, "ML")
            updateScoreBar(tvKeywordScore, pbKeywordScore, result.keywordScore, "Keyword")
            updateScoreBar(tvContextScore, pbContextScore, result.contextScore, "Context")
            updateScoreBar(tvFinalScore, pbFinalScore, result.finalScore, "Final")

            tvLastThreatLevel.text = result.threatLevel.name
            tvLastThreatLevel.setTextColor(when (result.threatLevel) {
                com.example.scamdetector.detection.hybrid.HybridScamDetector.ThreatLevel.CRITICAL -> Color.parseColor("#FF1744")
                com.example.scamdetector.detection.hybrid.HybridScamDetector.ThreatLevel.HIGH -> Color.parseColor("#FF5252")
                com.example.scamdetector.detection.hybrid.HybridScamDetector.ThreatLevel.MEDIUM -> Color.parseColor("#FFD740")
                else -> Color.parseColor("#00E676")
            })
            tvLastScamType.text = result.scamType ?: "none"
            tvLastKeywords.text = result.matchedKeywords.joinToString(", ").ifBlank { "none" }
        }
    }

    private fun updateScoreBar(textView: TextView, progressBar: ProgressBar, score: Float, label: String) {
        val pct = (score * 100).toInt()
        textView.text = "$label: ${String.format("%.1f%%", score * 100)}"
        progressBar.progress = pct
    }
}
