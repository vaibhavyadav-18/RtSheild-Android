package com.example.scamdetector

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import java.util.*

/**
 * Foreground Service that listens to microphone and runs scam detection.
 * Persists results to SharedPreferences and broadcasts to MainActivity.
 */
class ScamDetectionService : Service() {

    private val TAG = "ScamDetectionService"
    private val CHANNEL_ID = "ScamDetectionServiceChannel"
    private var speechRecognizer: SpeechRecognizer? = null
    private var recognizerIntent: Intent? = null
    private var isListening = false

    private lateinit var tokenizer: WordPieceTokenizer
    private lateinit var predictor: ScamPredictor
    private lateinit var prefs: SharedPreferences

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "Service Created")

        prefs = getSharedPreferences(MainActivity.PREFS_NAME, MODE_PRIVATE)

        // Initialize AI components
        try {
            tokenizer = WordPieceTokenizer(this, "vocab.txt")
            predictor = ScamPredictor(this, "scam_model.tflite")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to init AI components", e)
            stopSelf()
            return
        }

        createNotificationChannel()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, createNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(1, createNotification())
        }

        initSpeechRecognizer()
    }

    private fun initSpeechRecognizer() {
        Log.d(TAG, "Initializing Speech Recognizer...")

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Log.e(TAG, "Speech Recognition not available")
            Toast.makeText(this, "Speech Recognition not available", Toast.LENGTH_SHORT).show()
            stopSelf()
            return
        }

        try {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
            Log.d(TAG, "Speech Recognizer Created Successfully")
        } catch (e: Exception) {
            Log.e(TAG, "CRITICAL: Failed to create SpeechRecognizer", e)
            stopSelf()
            return
        }

        recognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra("android.speech.extra.DICTATION_MODE", true)
        }

        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { broadcastDebug("Ready to listen...") }
            override fun onBeginningOfSpeech() { broadcastDebug("Hearing speech...") }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { broadcastDebug("Processing speech...") }

            override fun onError(error: Int) {
                val message = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "Audio error"
                    SpeechRecognizer.ERROR_CLIENT -> "Client error"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Permissions error"
                    SpeechRecognizer.ERROR_NETWORK -> "Network error"
                    SpeechRecognizer.ERROR_NO_MATCH -> "No speech detected"
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Busy"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Timeout listening"
                    else -> "Unknown error"
                }

                if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    broadcastDebug("Error: $message ($error)")
                }

                if (isListening && error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    android.os.Handler(mainLooper).postDelayed({
                        if (isListening) startListening()
                    }, 500)
                }
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                matches?.firstOrNull()?.let { analyzeText(it) }
                if (isListening) startListening()
            }

            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        startListening()
    }

    private fun startListening() {
        isListening = true
        try {
            speechRecognizer?.startListening(recognizerIntent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start listening", e)
        }
    }

    private fun analyzeText(text: String) {
        try {
            val (inputIds, attentionMask) = tokenizer.encode(text)
            val scamProb = predictor.predict(inputIds, attentionMask)
            Log.d(TAG, "Prediction for '$text': $scamProb")

            val isThreat = scamProb >= 0.60f

            // Increment scan count
            val scanCount = prefs.getInt(MainActivity.KEY_SCAN_COUNT, 0) + 1
            prefs.edit().putInt(MainActivity.KEY_SCAN_COUNT, scanCount).apply()

            if (isThreat) {
                // Increment threat count
                val threatCount = prefs.getInt(MainActivity.KEY_THREAT_COUNT, 0) + 1
                prefs.edit().putInt(MainActivity.KEY_THREAT_COUNT, threatCount).apply()
                triggerScamAlert(text, scamProb)
            }

            // Broadcast result to MainActivity
            broadcastResult(text, scamProb, isThreat)

        } catch (e: Exception) {
            Log.e(TAG, "Error analyzing text", e)
        }
    }

    private fun broadcastDebug(text: String) {
        broadcastResult("[DEBUG] $text", 0f, false)
    }

    private fun broadcastResult(text: String, probability: Float, isThreat: Boolean) {
        val intent = Intent(MainActivity.ACTION_SCAN_RESULT).apply {
            putExtra(MainActivity.EXTRA_TEXT, text)
            putExtra(MainActivity.EXTRA_PROBABILITY, probability)
            putExtra(MainActivity.EXTRA_IS_THREAT, isThreat)
        }
        LocalBroadcastManager.getInstance(this).sendBroadcast(intent)
    }

    private fun triggerScamAlert(text: String, probability: Float) {
        Log.w(TAG, "SCAM DETECTED!")

        // Vibrate for tactile alert
        vibrateAlert()

        val intent = Intent(this, OverlayActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("confidence", (probability * 100).toInt())
            putExtra("detected_text", if (text.length > 100) text.take(100) + "…" else text)
        }
        startActivity(intent)
    }

    private fun vibrateAlert() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager
                val vibrator = vibratorManager.defaultVibrator
                vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 200, 100, 200, 100, 400), -1))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                @Suppress("DEPRECATION")
                val vibrator = getSystemService(VIBRATOR_SERVICE) as Vibrator
                vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 200, 100, 200, 100, 400), -1))
            } else {
                @Suppress("DEPRECATION")
                val vibrator = getSystemService(VIBRATOR_SERVICE) as Vibrator
                @Suppress("DEPRECATION")
                vibrator.vibrate(longArrayOf(0, 200, 100, 200, 100, 400), -1)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Vibration failed", e)
        }
    }

    private fun createNotification(): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text))
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(
                CHANNEL_ID,
                "Scam Detection Service Channel",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows when scam detection is actively monitoring"
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(serviceChannel)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isListening = false
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.destroy()
        } catch (e: Exception) {
            Log.e(TAG, "Error destroying speech recognizer", e)
        }
        try {
            if (::predictor.isInitialized) predictor.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error closing predictor", e)
        }
        super.onDestroy()
    }
}
