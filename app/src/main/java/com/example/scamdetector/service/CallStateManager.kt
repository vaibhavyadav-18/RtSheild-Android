package com.example.scamdetector.service

import android.content.Context
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Manages phone call state detection via TelephonyManager.
 *
 * API 31+: Uses TelephonyCallback (modern API)
 * API 24-30: Uses PhoneStateListener (deprecated but required for compat)
 *
 * Detection modes:
 *   CALL_ONLY  → Pipeline activates only during active calls
 *   ALWAYS_ON  → Pipeline runs continuously
 */
class CallStateManager(private val context: Context) {

    companion object {
        private const val TAG = "CallStateManager"
    }

    enum class CallState {
        IDLE,     // No call activity
        RINGING,  // Incoming call ringing
        ACTIVE    // Call in progress (off-hook)
    }

    private val _callState = MutableStateFlow(CallState.IDLE)
    val callState: StateFlow<CallState> = _callState

    private val telephonyManager: TelephonyManager =
        context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager

    private var isRegistered = false

    // API 31+ callback
    private var telephonyCallback: Any? = null

    // API 24-30 listener
    @Suppress("DEPRECATION")
    private var phoneStateListener: PhoneStateListener? = null

    /**
     * Start listening for call state changes.
     * Requires READ_PHONE_STATE permission.
     */
    fun start() {
        if (isRegistered) {
            Log.w(TAG, "Already registered")
            return
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                registerModernCallback()
            } else {
                registerLegacyListener()
            }
            isRegistered = true
            Log.d(TAG, "Call state monitoring started")
        } catch (e: SecurityException) {
            Log.e(TAG, "READ_PHONE_STATE permission not granted", e)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to register telephony listener", e)
        }
    }

    /** Stop listening for call state changes. */
    fun stop() {
        if (!isRegistered) return

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                unregisterModernCallback()
            } else {
                unregisterLegacyListener()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error unregistering telephony listener", e)
        }

        isRegistered = false
        _callState.value = CallState.IDLE
        Log.d(TAG, "Call state monitoring stopped")
    }

    /** Whether the phone is currently in an active call. */
    val isInCall: Boolean
        get() = _callState.value == CallState.ACTIVE

    /** Whether the phone is ringing with an incoming call. */
    val isRinging: Boolean
        get() = _callState.value == CallState.RINGING

    // ═══════════════════════════════════════
    // Modern API (Android 12+)
    // ═══════════════════════════════════════

    @Suppress("NewApi")
    private fun registerModernCallback() {
        val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
            override fun onCallStateChanged(state: Int) {
                handleCallStateChanged(state)
            }
        }
        telephonyCallback = callback
        telephonyManager.registerTelephonyCallback(context.mainExecutor, callback)
    }

    @Suppress("NewApi")
    private fun unregisterModernCallback() {
        (telephonyCallback as? TelephonyCallback)?.let {
            telephonyManager.unregisterTelephonyCallback(it)
        }
        telephonyCallback = null
    }

    // ═══════════════════════════════════════
    // Legacy API (Android 7-11)
    // ═══════════════════════════════════════

    @Suppress("DEPRECATION")
    private fun registerLegacyListener() {
        phoneStateListener = object : PhoneStateListener() {
            override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                handleCallStateChanged(state)
            }
        }
        telephonyManager.listen(phoneStateListener, PhoneStateListener.LISTEN_CALL_STATE)
    }

    @Suppress("DEPRECATION")
    private fun unregisterLegacyListener() {
        phoneStateListener?.let {
            telephonyManager.listen(it, PhoneStateListener.LISTEN_NONE)
        }
        phoneStateListener = null
    }

    // ═══════════════════════════════════════
    // Shared handler
    // ═══════════════════════════════════════

    private fun handleCallStateChanged(state: Int) {
        val newState = when (state) {
            TelephonyManager.CALL_STATE_RINGING -> CallState.RINGING
            TelephonyManager.CALL_STATE_OFFHOOK -> CallState.ACTIVE
            TelephonyManager.CALL_STATE_IDLE -> CallState.IDLE
            else -> CallState.IDLE
        }

        if (_callState.value != newState) {
            Log.d(TAG, "Call state: ${_callState.value} → $newState")
            _callState.value = newState
        }
    }
}
