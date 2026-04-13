package com.example.scamdetector.util

import android.content.Context
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Utility extensions used across the app.
 */

/** Convert dp to px. */
fun Context.dpToPx(dp: Int): Int =
    (dp * resources.displayMetrics.density).toInt()

/** Show a short toast. */
fun Context.showToast(message: String) {
    Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

/** Format milliseconds into human-readable uptime string. */
fun formatUptime(ms: Long): String {
    val totalSec = ms / 1000
    val hours = totalSec / 3600
    val mins = (totalSec % 3600) / 60
    val secs = totalSec % 60
    return if (hours > 0) String.format("%dh %02dm", hours, mins)
    else String.format("%dm %02ds", mins, secs)
}

/** Format a relative timestamp. */
fun formatRelativeTime(timestampMs: Long): String {
    if (timestampMs == 0L) return ""
    val diff = System.currentTimeMillis() - timestampMs
    return when {
        diff < 60_000 -> "just now"
        diff < 3_600_000 -> "${diff / 60_000}m ago"
        diff < 86_400_000 -> "${diff / 3_600_000}h ago"
        else -> "${diff / 86_400_000}d ago"
    }
}

/** Create a supervised coroutine scope for services. */
fun createServiceScope(): CoroutineScope =
    CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

/** Cancel a service scope safely. */
fun CoroutineScope.cancelSafely() {
    try {
        cancel()
    } catch (_: Exception) { }
}
