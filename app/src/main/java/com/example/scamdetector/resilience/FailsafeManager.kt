package com.example.scamdetector.resilience

import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Centralized crash recovery manager for pipeline components.
 *
 * Monitors STT, ML, Audio, and Pipeline components.
 * Retry policy: exponential backoff (500ms → 1s → 2s → 4s → 8s).
 * Max 5 retries per component per session.
 * After max retries: degrades gracefully (e.g., keyword-only detection).
 */
class FailsafeManager {

    companion object {
        private const val TAG = "FailsafeManager"
        private const val MAX_RETRIES = 5
        private const val INITIAL_BACKOFF_MS = 500L
        private const val MAX_BACKOFF_MS = 8000L
    }

    enum class Component { STT, ML_PREDICTOR, AUDIO, PIPELINE }

    sealed class FailsafeEvent {
        data class ComponentRestarted(val component: Component, val attempt: Int) : FailsafeEvent()
        data class ComponentFailed(val component: Component, val error: String) : FailsafeEvent()
        data class DegradedMode(val reason: String) : FailsafeEvent()
        data object RecoveryComplete : FailsafeEvent()
    }

    data class ComponentState(
        val retryCount: Int = 0,
        val lastError: String? = null,
        val isHealthy: Boolean = true,
        val isDegraded: Boolean = false
    )

    private val componentStates = mutableMapOf<Component, ComponentState>()
    private val restartCallbacks = mutableMapOf<Component, suspend () -> Boolean>()

    private val _events = MutableSharedFlow<FailsafeEvent>(replay = 0, extraBufferCapacity = 20)
    val events: SharedFlow<FailsafeEvent> = _events

    private val _isDegradedMode = MutableStateFlow(false)
    val isDegradedMode: StateFlow<Boolean> = _isDegradedMode

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    init {
        Component.entries.forEach { component ->
            componentStates[component] = ComponentState()
        }
    }

    /**
     * Register a restart callback for a component.
     * The callback should attempt to restart the component and return true on success.
     */
    fun registerRestartCallback(component: Component, callback: suspend () -> Boolean) {
        restartCallbacks[component] = callback
    }

    /**
     * Report a component failure. Triggers retry logic.
     */
    fun reportFailure(component: Component, error: String) {
        val state = componentStates[component] ?: ComponentState()
        val newState = state.copy(
            retryCount = state.retryCount + 1,
            lastError = error,
            isHealthy = false
        )
        componentStates[component] = newState

        Log.e(TAG, "${component.name} failed (attempt ${newState.retryCount}): $error")

        if (newState.retryCount > MAX_RETRIES) {
            // Max retries exceeded — enter degraded mode
            handleMaxRetriesExceeded(component, error)
        } else {
            // Attempt restart with backoff
            scope.launch {
                attemptRestart(component, newState.retryCount)
            }
        }
    }

    /**
     * Report a component as healthy (after successful restart or normal operation).
     */
    fun reportHealthy(component: Component) {
        componentStates[component] = ComponentState() // Reset state
        Log.d(TAG, "${component.name} is healthy")

        // Check if all components are healthy to exit degraded mode
        if (componentStates.values.all { it.isHealthy }) {
            _isDegradedMode.value = false
            scope.launch {
                _events.emit(FailsafeEvent.RecoveryComplete)
            }
        }
    }

    /** Get the current state of a component. */
    fun getComponentState(component: Component): ComponentState =
        componentStates[component] ?: ComponentState()

    /** Get all component states (for debug dashboard). */
    fun getAllStates(): Map<Component, ComponentState> = componentStates.toMap()

    /** Reset all retry counters (e.g., on new session start). */
    fun resetAll() {
        Component.entries.forEach { component ->
            componentStates[component] = ComponentState()
        }
        _isDegradedMode.value = false
    }

    fun destroy() {
        scope.cancel()
    }

    // ═══════════════════════════════════════
    // Internal
    // ═══════════════════════════════════════

    private suspend fun attemptRestart(component: Component, attempt: Int) {
        // Exponential backoff: 500ms, 1s, 2s, 4s, 8s
        val backoff = (INITIAL_BACKOFF_MS * (1L shl (attempt - 1).coerceAtMost(4)))
            .coerceAtMost(MAX_BACKOFF_MS)

        Log.d(TAG, "Retrying ${component.name} in ${backoff}ms (attempt $attempt)")
        delay(backoff)

        val callback = restartCallbacks[component]
        if (callback == null) {
            Log.w(TAG, "No restart callback registered for ${component.name}")
            return
        }

        try {
            val success = callback()
            if (success) {
                componentStates[component] = componentStates[component]?.copy(isHealthy = true)
                    ?: ComponentState()
                _events.emit(FailsafeEvent.ComponentRestarted(component, attempt))
                Log.d(TAG, "${component.name} restarted successfully on attempt $attempt")
            } else {
                reportFailure(component, "Restart returned false")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Restart failed for ${component.name}", e)
            reportFailure(component, e.message ?: "Unknown restart error")
        }
    }

    private fun handleMaxRetriesExceeded(component: Component, error: String) {
        Log.e(TAG, "${component.name} exceeded max retries ($MAX_RETRIES)")
        componentStates[component] = componentStates[component]?.copy(isDegraded = true)
            ?: ComponentState(isDegraded = true)

        _isDegradedMode.value = true

        scope.launch {
            _events.emit(FailsafeEvent.ComponentFailed(component, error))
            _events.emit(
                FailsafeEvent.DegradedMode(
                    "${component.name} failed after $MAX_RETRIES attempts. " +
                            "Running in degraded mode (keyword-only detection)."
                )
            )
        }
    }
}
