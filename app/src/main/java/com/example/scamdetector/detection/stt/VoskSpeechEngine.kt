package com.example.scamdetector.detection.stt

import android.content.Context
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.io.IOException

/**
 * Offline speech-to-text engine using Vosk.
 *
 * Unpacks the Vosk model from assets on first launch (cached after).
 * Uses Vosk's SpeechService which manages its own AudioRecord internally.
 * Emits partial and final transcription results via SharedFlow.
 */
class VoskSpeechEngine(private val context: Context) {

    companion object {
        private const val TAG = "VoskSpeechEngine"
        private const val MODEL_ASSETS_DIR = "model-en-us"
        private const val MODEL_TARGET_DIR = "model"
        private const val SAMPLE_RATE = 16000.0f
    }

    /** Transcription result types. */
    sealed class TranscriptionResult {
        data class Partial(val text: String) : TranscriptionResult()
        data class Final(val text: String) : TranscriptionResult()
    }

    /** Model loading state. */
    enum class ModelState { NOT_LOADED, LOADING, READY, ERROR }

    private var model: Model? = null
    private var speechService: SpeechService? = null

    private val _transcriptions = MutableSharedFlow<TranscriptionResult>(
        replay = 0, extraBufferCapacity = 20
    )
    val transcriptions: SharedFlow<TranscriptionResult> = _transcriptions

    private val _modelState = MutableStateFlow(ModelState.NOT_LOADED)
    val modelState: StateFlow<ModelState> = _modelState

    private val _lastPartialText = MutableStateFlow("")
    val lastPartialText: StateFlow<String> = _lastPartialText

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    val isListening: Boolean get() = speechService != null

    /**
     * Initialize and load the Vosk model from assets.
     * This is async — observe [modelState] to know when ready.
     */
    fun initModel() {
        if (_modelState.value == ModelState.LOADING || _modelState.value == ModelState.READY) {
            Log.d(TAG, "Model already ${_modelState.value}")
            return
        }

        _modelState.value = ModelState.LOADING
        Log.d(TAG, "Unpacking Vosk model from assets...")

        StorageService.unpack(
            context,
            MODEL_ASSETS_DIR,
            MODEL_TARGET_DIR,
            /* onComplete */ { loadedModel ->
                model = loadedModel
                _modelState.value = ModelState.READY
                Log.d(TAG, "Vosk model loaded successfully")
            },
            /* onError */ { exception ->
                Log.e(TAG, "Failed to load Vosk model", exception)
                _modelState.value = ModelState.ERROR
            }
        )
    }

    /**
     * Start listening via microphone.
     * Model must be in READY state. Use [initModel] first.
     */
    fun startListening(): Boolean {
        val currentModel = model
        if (currentModel == null || _modelState.value != ModelState.READY) {
            Log.e(TAG, "Cannot start listening — model not ready (state=${_modelState.value})")
            return false
        }

        if (isListening) {
            Log.w(TAG, "Already listening")
            return true
        }

        try {
            val recognizer = Recognizer(currentModel, SAMPLE_RATE)
            speechService = SpeechService(recognizer, SAMPLE_RATE)
            speechService?.startListening(recognitionListener)
            Log.d(TAG, "Vosk listening started")
            return true
        } catch (e: IOException) {
            Log.e(TAG, "Failed to start Vosk SpeechService", e)
            return false
        }
    }

    /** Stop listening. */
    fun stopListening() {
        try {
            speechService?.stop()
            speechService?.shutdown()
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping SpeechService", e)
        }
        speechService = null
        _lastPartialText.value = ""
        Log.d(TAG, "Vosk listening stopped")
    }

    /** Pause/resume listening. */
    fun setPause(paused: Boolean) {
        speechService?.setPause(paused)
    }

    /** Release all resources. */
    fun destroy() {
        stopListening()
        model?.close()
        model = null
        _modelState.value = ModelState.NOT_LOADED
        scope.cancel()
    }

    // ═══════════════════════════════════════
    // RecognitionListener callbacks
    // ═══════════════════════════════════════

    private val recognitionListener = object : RecognitionListener {

        override fun onPartialResult(hypothesis: String?) {
            hypothesis ?: return
            val text = parseVoskJson(hypothesis, "partial")
            if (text.isNotBlank()) {
                _lastPartialText.value = text
                scope.launch {
                    _transcriptions.emit(TranscriptionResult.Partial(text))
                }
            }
        }

        override fun onResult(hypothesis: String?) {
            hypothesis ?: return
            val text = parseVoskJson(hypothesis, "text")
            if (text.isNotBlank()) {
                _lastPartialText.value = ""
                scope.launch {
                    _transcriptions.emit(TranscriptionResult.Final(text))
                }
            }
        }

        override fun onFinalResult(hypothesis: String?) {
            hypothesis ?: return
            val text = parseVoskJson(hypothesis, "text")
            if (text.isNotBlank()) {
                scope.launch {
                    _transcriptions.emit(TranscriptionResult.Final(text))
                }
            }
        }

        override fun onError(exception: Exception?) {
            Log.e(TAG, "Vosk recognition error", exception)
        }

        override fun onTimeout() {
            Log.d(TAG, "Vosk recognition timeout — restarting")
            // Auto-restart on timeout for continuous listening
            stopListening()
            startListening()
        }
    }

    /** Parse Vosk's JSON result format. */
    private fun parseVoskJson(json: String, key: String): String {
        return try {
            JSONObject(json).optString(key, "").trim()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse Vosk JSON: $json", e)
            ""
        }
    }
}
