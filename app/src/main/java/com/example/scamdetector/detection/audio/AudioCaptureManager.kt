package com.example.scamdetector.detection.audio

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.scamdetector.RtShieldApp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.sqrt

/**
 * Manages real-time audio capture via AudioRecord API.
 *
 * Configuration: 16kHz, Mono, PCM 16-bit (Vosk requirement).
 * Features:
 *   - Circular buffer for continuous capture
 *   - Basic noise gate (RMS-based silence detection)
 *   - Emits audio chunks via SharedFlow
 */
class AudioCaptureManager {

    companion object {
        private const val TAG = "AudioCaptureManager"
        const val SAMPLE_RATE = 16000
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT

        /** Chunk size in samples (~250ms at 16kHz). */
        private const val CHUNK_SAMPLES = 4000

        /** RMS threshold below which audio is considered silence. */
        private const val SILENCE_RMS_THRESHOLD = 300f
    }

    enum class CaptureState { IDLE, RECORDING, ERROR }

    private var audioRecord: AudioRecord? = null
    private var captureJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val _audioChunks = MutableSharedFlow<ShortArray>(replay = 0, extraBufferCapacity = 10)
    val audioChunks: SharedFlow<ShortArray> = _audioChunks

    private val _state = MutableStateFlow(CaptureState.IDLE)
    val state: StateFlow<CaptureState> = _state

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel

    val isActive: Boolean get() = _state.value == CaptureState.RECORDING

    /**
     * Start capturing audio from the microphone.
     * Requires RECORD_AUDIO permission to be granted.
     */
    fun start(): Boolean {
        if (isActive) {
            Log.w(TAG, "Already recording")
            return true
        }

        val context = RtShieldApp.getInstance()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Log.e(TAG, "RECORD_AUDIO permission not granted")
            _state.value = CaptureState.ERROR
            return false
        }

        val minBufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        if (minBufferSize == AudioRecord.ERROR || minBufferSize == AudioRecord.ERROR_BAD_VALUE) {
            Log.e(TAG, "Invalid AudioRecord buffer size: $minBufferSize")
            _state.value = CaptureState.ERROR
            return false
        }

        // Use at least 2x the minimum buffer to avoid overruns
        val bufferSize = maxOf(minBufferSize * 2, CHUNK_SAMPLES * 2 * 2)

        try {
            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                bufferSize
            )

            if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "AudioRecord failed to initialize")
                audioRecord?.release()
                audioRecord = null
                _state.value = CaptureState.ERROR
                return false
            }

            audioRecord?.startRecording()
            _state.value = CaptureState.RECORDING
            startCaptureLoop()
            Log.d(TAG, "Audio capture started (buffer=$bufferSize)")
            return true

        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException starting AudioRecord", e)
            _state.value = CaptureState.ERROR
            return false
        } catch (e: Exception) {
            Log.e(TAG, "Error starting AudioRecord", e)
            _state.value = CaptureState.ERROR
            return false
        }
    }

    /** Stop capturing audio and release resources. */
    fun stop() {
        captureJob?.cancel()
        captureJob = null

        try {
            audioRecord?.stop()
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping AudioRecord", e)
        }

        try {
            audioRecord?.release()
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing AudioRecord", e)
        }

        audioRecord = null
        _state.value = CaptureState.IDLE
        _rmsLevel.value = 0f
        Log.d(TAG, "Audio capture stopped")
    }

    /** Release all resources. Call when done permanently. */
    fun destroy() {
        stop()
        scope.cancel()
    }

    private fun startCaptureLoop() {
        captureJob = scope.launch {
            val buffer = ShortArray(CHUNK_SAMPLES)

            while (isActive && _state.value == CaptureState.RECORDING) {
                val read = audioRecord?.read(buffer, 0, CHUNK_SAMPLES) ?: -1

                if (read > 0) {
                    val rms = computeRMS(buffer, read)
                    _rmsLevel.value = rms

                    // Noise gate: only emit if audio is above silence threshold
                    if (rms > SILENCE_RMS_THRESHOLD) {
                        val chunk = buffer.copyOf(read)
                        _audioChunks.emit(chunk)
                    }
                } else if (read < 0) {
                    Log.e(TAG, "AudioRecord read error: $read")
                    _state.value = CaptureState.ERROR
                    break
                }
            }
        }
    }

    /** Compute Root Mean Square (RMS) of audio buffer for level detection. */
    private fun computeRMS(buffer: ShortArray, length: Int): Float {
        if (length == 0) return 0f
        var sum = 0.0
        for (i in 0 until length) {
            val sample = buffer[i].toDouble()
            sum += sample * sample
        }
        return sqrt(sum / length).toFloat()
    }
}
