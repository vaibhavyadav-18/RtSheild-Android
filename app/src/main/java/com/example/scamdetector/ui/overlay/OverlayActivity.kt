package com.example.scamdetector.ui.overlay

import android.content.Intent
import android.os.Bundle
import android.os.CountDownTimer
import android.view.Gravity
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.view.animation.TranslateAnimation
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.scamdetector.R
import com.example.scamdetector.RtShieldApp

/**
 * Floating alert overlay for scam detection results.
 *
 * Enhanced with:
 * - Scam type badge
 * - Threat level indicator
 * - Auto-dismiss countdown timer
 * - Matched keywords display
 */
class OverlayActivity : AppCompatActivity() {

    private var countdownTimer: CountDownTimer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Window flags for overlay behavior
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                        WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        )

        setContentView(R.layout.activity_overlay)

        // Position at top
        window.attributes = window.attributes.apply {
            width = WindowManager.LayoutParams.MATCH_PARENT
            height = WindowManager.LayoutParams.WRAP_CONTENT
            gravity = Gravity.TOP
        }

        populateFromIntent(intent)
        startAutoDismiss()
        animateEntry()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        populateFromIntent(intent)
        // Restart auto-dismiss
        countdownTimer?.cancel()
        startAutoDismiss()
    }

    override fun onDestroy() {
        countdownTimer?.cancel()
        super.onDestroy()
    }

    private fun populateFromIntent(intent: Intent) {
        val confidence = intent.getIntExtra("confidence", 0)
        val detectedText = intent.getStringExtra("detected_text") ?: ""
        val scamType = intent.getStringExtra("scam_type") ?: ""
        val threatLevel = intent.getStringExtra("threat_level") ?: "HIGH"
        val keywords = intent.getStringExtra("keywords") ?: ""

        // Confidence
        findViewById<TextView>(R.id.tvConfidence).text =
            getString(R.string.overlay_confidence, confidence)

        // Detected text
        if (detectedText.isNotBlank()) {
            findViewById<TextView>(R.id.tvDetectedText).text = "\"$detectedText\""
        }

        // Scam type badge
        val tvScamType = findViewById<TextView>(R.id.tvScamType)
        if (scamType.isNotBlank() && scamType != "unknown") {
            tvScamType.text = formatScamType(scamType)
            tvScamType.visibility = android.view.View.VISIBLE
        } else {
            tvScamType.visibility = android.view.View.GONE
        }

        // Threat level
        val tvThreatLevel = findViewById<TextView>(R.id.tvThreatLevel)
        tvThreatLevel.text = "Threat: $threatLevel"

        // Keywords
        val tvKeywords = findViewById<TextView>(R.id.tvKeywords)
        if (keywords.isNotBlank()) {
            tvKeywords.text = "Keywords: $keywords"
            tvKeywords.visibility = android.view.View.VISIBLE
        } else {
            tvKeywords.visibility = android.view.View.GONE
        }

        // Dismiss button
        findViewById<Button>(R.id.btnDismiss).setOnClickListener {
            finish()
            overridePendingTransition(0, android.R.anim.slide_out_right)
        }
    }

    private fun startAutoDismiss() {
        val seconds = RtShieldApp.getInstance().preferences.autoDismissSeconds
        if (seconds <= 0) return

        val tvCountdown = findViewById<TextView>(R.id.tvCountdown)
        tvCountdown.visibility = android.view.View.VISIBLE

        countdownTimer = object : CountDownTimer(seconds * 1000L, 1000) {
            override fun onTick(millisLeft: Long) {
                val secsLeft = (millisLeft / 1000).toInt() + 1
                tvCountdown.text = "Auto-dismiss in ${secsLeft}s"
            }

            override fun onFinish() {
                finish()
            }
        }.start()
    }

    private fun animateEntry() {
        val rootView = findViewById<android.view.View>(android.R.id.content)
        val slideIn = TranslateAnimation(0f, 0f, -500f, 0f).apply {
            duration = 400
            fillAfter = true
            interpolator = OvershootInterpolator(0.8f)
        }
        rootView.startAnimation(slideIn)
    }

    private fun formatScamType(type: String): String {
        return when (type) {
            "banking" -> "🏦 Banking Scam"
            "upi_kyc" -> "📱 UPI/KYC Scam"
            "tech_support" -> "💻 Tech Support Scam"
            "lottery" -> "🎰 Lottery/Prize Scam"
            "government" -> "🏛️ Government Scam"
            "gift_card" -> "🎁 Gift Card Scam"
            else -> "⚠ $type"
        }
    }
}
