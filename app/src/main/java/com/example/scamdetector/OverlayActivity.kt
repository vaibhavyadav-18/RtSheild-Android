package com.example.scamdetector

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.view.animation.TranslateAnimation
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * Transparent Activity that appears as a floating banner for scam alerts.
 * Displays the detection confidence and detected text snippet.
 */
class OverlayActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Window flags to make it pop over everything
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

        // Set window to top of screen and full width
        val params = window.attributes
        params.width = WindowManager.LayoutParams.MATCH_PARENT
        params.height = WindowManager.LayoutParams.WRAP_CONTENT
        params.gravity = android.view.Gravity.TOP
        window.attributes = params

        // Populate from intent extras
        val confidence = intent.getIntExtra("confidence", 0)
        val detectedText = intent.getStringExtra("detected_text")

        findViewById<TextView>(R.id.tvConfidence).text =
            getString(R.string.overlay_confidence, confidence)

        if (!detectedText.isNullOrBlank()) {
            findViewById<TextView>(R.id.tvDetectedText).text =
                "\"$detectedText\""
        }

        // Dismiss button
        findViewById<Button>(R.id.btnDismiss).setOnClickListener {
            finish()
            overridePendingTransition(0, android.R.anim.slide_out_right)
        }

        // Entry animation: slide down from top
        val rootView = findViewById<android.view.View>(android.R.id.content)
        val slideIn = TranslateAnimation(0f, 0f, -500f, 0f).apply {
            duration = 400
            fillAfter = true
            interpolator = android.view.animation.OvershootInterpolator(0.8f)
        }
        rootView.startAnimation(slideIn)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)

        // Update displayed data if re-opened
        val confidence = intent.getIntExtra("confidence", 0)
        val detectedText = intent.getStringExtra("detected_text")

        findViewById<TextView>(R.id.tvConfidence).text =
            getString(R.string.overlay_confidence, confidence)

        if (!detectedText.isNullOrBlank()) {
            findViewById<TextView>(R.id.tvDetectedText).text =
                "\"$detectedText\""
        }
    }
}
