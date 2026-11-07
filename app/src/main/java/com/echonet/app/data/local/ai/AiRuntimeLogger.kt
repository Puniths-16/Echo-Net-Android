package com.echonet.app.data.local.ai

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Represents a single log entry from the AI runtime.
 */
data class AiLogEntry(
    val timestamp: Long,
    val level: AiLogLevel,
    val event: String,
    val details: String
)

/**
 * Severity levels for AI runtime log entries.
 */
enum class AiLogLevel {
    INFO, WARNING, ERROR, CRITICAL
}

/**
 * Lightweight, local-only, privacy-safe analytics logger for the AI runtime.
 *
 * Tracks model load failures, inference crashes, watchdog kills,
 * thermal shutdowns, and fallback activations. All logs remain on-device
 * and are never transmitted over the network.
 *
 * Uses a bounded in-memory ring buffer to prevent unbounded memory growth.
 */
@Singleton
class AiRuntimeLogger @Inject constructor() {

    companion object {
        private const val TAG = "AiRuntimeLogger"
        private const val MAX_LOG_ENTRIES = 200
    }

    private val logs = ConcurrentLinkedQueue<AiLogEntry>()

    private fun addEntry(level: AiLogLevel, event: String, details: String) {
        val entry = AiLogEntry(
            timestamp = System.currentTimeMillis(),
            level = level,
            event = event,
            details = details
        )
        logs.add(entry)

        // Trim oldest entries if we exceed the cap
        while (logs.size > MAX_LOG_ENTRIES) {
            logs.poll()
        }

        // Mirror to Android logcat for debugging
        when (level) {
            AiLogLevel.INFO -> Log.i(TAG, "[$event] $details")
            AiLogLevel.WARNING -> Log.w(TAG, "[$event] $details")
            AiLogLevel.ERROR -> Log.e(TAG, "[$event] $details")
            AiLogLevel.CRITICAL -> Log.e(TAG, "🚨 CRITICAL [$event] $details")
        }
    }

    /** Logs a model load failure. */
    fun logModelLoadFailure(modelId: String, error: String) {
        addEntry(AiLogLevel.ERROR, "MODEL_LOAD_FAILURE", "modelId=$modelId error=$error")
    }

    /** Logs an inference crash. */
    fun logInferenceCrash(modelId: String, error: String) {
        addEntry(AiLogLevel.CRITICAL, "INFERENCE_CRASH", "modelId=$modelId error=$error")
    }

    /** Logs a watchdog kill (inference timeout). */
    fun logWatchdogKill(modelId: String, reason: String) {
        addEntry(AiLogLevel.WARNING, "WATCHDOG_KILL", "modelId=$modelId reason=$reason")
    }

    /** Logs a thermal shutdown event. */
    fun logThermalShutdown(severity: ThermalSeverity) {
        addEntry(AiLogLevel.CRITICAL, "THERMAL_SHUTDOWN", "severity=$severity")
    }

    /** Logs a fallback engine activation. */
    fun logFallbackActivation(reason: String) {
        addEntry(AiLogLevel.INFO, "FALLBACK_ACTIVATION", "reason=$reason")
    }

    /** Logs a successful model load. */
    fun logModelLoadSuccess(modelId: String) {
        addEntry(AiLogLevel.INFO, "MODEL_LOAD_SUCCESS", "modelId=$modelId")
    }

    /** Logs an inference completion. */
    fun logInferenceComplete(modelId: String, durationMs: Long, tokenCount: Int) {
        addEntry(
            AiLogLevel.INFO,
            "INFERENCE_COMPLETE",
            "modelId=$modelId duration=${durationMs}ms tokens=$tokenCount"
        )
    }

    /**
     * Returns recent log entries, newest first.
     */
    fun getRecentLogs(limit: Int = 50): List<AiLogEntry> {
        return logs.toList().takeLast(limit).reversed()
    }

    /**
     * Returns all log entries.
     */
    fun getAllLogs(): List<AiLogEntry> = logs.toList()

    /**
     * Clears all log entries.
     */
    fun clearLogs() {
        logs.clear()
    }
}
