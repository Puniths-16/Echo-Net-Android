package com.echonet.app.data.local.ai

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Severity levels for device thermal state.
 */
enum class ThermalSeverity {
    NOMINAL,    // Device is cool, full performance allowed
    MODERATE,   // Slightly warm — reduce context size
    SEVERE,     // Hot — throttle token rate significantly
    CRITICAL    // Overheating — force fallback, stop inference
}

/**
 * Memory pressure levels.
 */
enum class MemoryPressure {
    LOW,        // Plenty of free RAM (> 512 MB buffer)
    MODERATE,   // Getting tight (256 MB - 512 MB free) — reduce batch sizes
    HIGH        // Critically low (< 128 MB free) — force fallback
}

/**
 * Battery status snapshot.
 */
data class BatteryStatus(
    val level: Int,         // 0-100
    val isCharging: Boolean,
    val temperature: Int    // in tenths of a degree Celsius (e.g. 320 = 32.0°C)
)

/**
 * Runtime guard that monitors device health (battery, thermal, memory)
 * and enforces strict resource budgeting for offline AI inference.
 *
 * Enforces:
 * - Strict memory budgeting: < 1.5 GB allocation limit with a mandatory 512 MB safety buffer.
 * - Battery preservation: throttles when battery <= 15% (unplugged) and forces fallback in Crisis mode.
 * - Thermal safeguards: prevents thermal runaway under disaster field conditions.
 */
@Singleton
class AiRuntimeGuard @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "AiRuntimeGuard"

        /** Maximum time (ms) an inference job is allowed to run before being killed. */
        const val MAX_INFERENCE_TIMEOUT_MS = 60_000L

        /** Maximum allowed RAM allocation budget for AI models (1.5 GB). */
        const val MAX_ALLOWED_RAM_BUDGET_MB = 1536L

        /** Minimum safety memory buffer (MB) reserved for background mesh and system stability. */
        const val MESH_SYSTEM_RESERVE_RAM_MB = 512L

        /** Battery level below which inference is throttled. */
        const val LOW_BATTERY_THRESHOLD = 15

        /** Battery level below which inference is blocked entirely to protect device life. */
        const val CRITICAL_BATTERY_THRESHOLD = 5

        /** Battery temperature (tenths °C) thresholds. */
        private const val THERMAL_MODERATE_THRESHOLD = 380  // 38.0°C
        private const val THERMAL_SEVERE_THRESHOLD = 420    // 42.0°C
        private const val THERMAL_CRITICAL_THRESHOLD = 450  // 45.0°C

        /** Free memory (MB) thresholds. */
        private const val MEMORY_MODERATE_THRESHOLD_MB = 512
        private const val MEMORY_HIGH_THRESHOLD_MB = 128
    }

    /**
     * Verifies whether the system has sufficient available RAM to safely allocate
     * the requested model memory budget while preserving the mandatory mesh/system reserve.
     *
     * @param ramRequirementMb Expected RAM requirement in MB (default 1024 MB for Qwen3-0.6B).
     * @return True if safe to load model into RAM, false if it exceeds budget or leaves insufficient free memory.
     */
    fun canAllocateModelMemory(ramRequirementMb: Int = 1024): Boolean {
        if (ramRequirementMb > MAX_ALLOWED_RAM_BUDGET_MB) {
            Log.w(TAG, "Requested model RAM ($ramRequirementMb MB) exceeds max budget ($MAX_ALLOWED_RAM_BUDGET_MB MB)")
            return false
        }

        return try {
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            activityManager.getMemoryInfo(memInfo)
            val freeMb = memInfo.availMem / (1024 * 1024)

            val safe = freeMb >= (ramRequirementMb + MESH_SYSTEM_RESERVE_RAM_MB)
            if (!safe) {
                Log.w(TAG, "Insufficient free RAM ($freeMb MB) for model ($ramRequirementMb MB) + reserve ($MESH_SYSTEM_RESERVE_RAM_MB MB)")
            }
            safe
        } catch (e: Exception) {
            Log.w(TAG, "Failed to inspect system memory for allocation check", e)
            true
        }
    }

    /**
     * Reads current battery status from system.
     */
    fun monitorBattery(): BatteryStatus {
        return try {
            val batteryIntent = context.registerReceiver(
                null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )
            val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
            val temp = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0

            BatteryStatus(
                level = if (scale > 0) (level * 100) / scale else level,
                isCharging = plugged != 0,
                temperature = temp
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read battery status", e)
            BatteryStatus(level = 50, isCharging = false, temperature = 300)
        }
    }

    /**
     * Evaluates thermal severity using Android PowerManager thermal status (API 29+)
     * or battery temperature fallback.
     */
    fun monitorThermal(): ThermalSeverity {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                val thermalStatus = powerManager?.currentThermalStatus
                if (thermalStatus != null) {
                    when (thermalStatus) {
                        PowerManager.THERMAL_STATUS_CRITICAL,
                        PowerManager.THERMAL_STATUS_EMERGENCY,
                        PowerManager.THERMAL_STATUS_SHUTDOWN -> return ThermalSeverity.CRITICAL
                        PowerManager.THERMAL_STATUS_SEVERE -> return ThermalSeverity.SEVERE
                        PowerManager.THERMAL_STATUS_MODERATE -> return ThermalSeverity.MODERATE
                        PowerManager.THERMAL_STATUS_LIGHT,
                        PowerManager.THERMAL_STATUS_NONE -> return ThermalSeverity.NOMINAL
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to read PowerManager thermal status, falling back to battery temp", e)
            }
        }

        val battery = monitorBattery()
        return when {
            battery.temperature >= THERMAL_CRITICAL_THRESHOLD -> ThermalSeverity.CRITICAL
            battery.temperature >= THERMAL_SEVERE_THRESHOLD -> ThermalSeverity.SEVERE
            battery.temperature >= THERMAL_MODERATE_THRESHOLD -> ThermalSeverity.MODERATE
            else -> ThermalSeverity.NOMINAL
        }
    }

    /**
     * Evaluates memory pressure from available system RAM.
     */
    fun monitorMemory(): MemoryPressure {
        return try {
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            activityManager.getMemoryInfo(memInfo)
            val availMb = memInfo.availMem / (1024 * 1024)

            when {
                availMb < MEMORY_HIGH_THRESHOLD_MB -> MemoryPressure.HIGH
                availMb < MEMORY_MODERATE_THRESHOLD_MB -> MemoryPressure.MODERATE
                else -> MemoryPressure.LOW
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read memory info", e)
            MemoryPressure.LOW
        }
    }

    /**
     * Returns true if inference should be throttled (reduced context / generation tokens).
     */
    fun shouldThrottle(): Boolean {
        val thermal = monitorThermal()
        val memory = monitorMemory()
        val battery = monitorBattery()

        return thermal >= ThermalSeverity.MODERATE ||
                memory >= MemoryPressure.MODERATE ||
                (!battery.isCharging && battery.level <= LOW_BATTERY_THRESHOLD)
    }

    /**
     * Returns true if the AI runtime should be bypassed in favor of deterministic emergency protocols.
     *
     * @param disasterMode When true, battery <= 15% immediately forces fallback to conserve battery for mesh communication.
     */
    fun shouldForceFallback(disasterMode: Boolean = false): Boolean {
        val thermal = monitorThermal()
        val memory = monitorMemory()
        val battery = monitorBattery()

        // Critical battery (< 5%) forces fallback in all modes
        if (!battery.isCharging && battery.level < CRITICAL_BATTERY_THRESHOLD) {
            return true
        }

        // In disaster/crisis mode, battery <= 15% forces fallback to preserve mesh/SOS operations
        if (disasterMode && !battery.isCharging && battery.level <= LOW_BATTERY_THRESHOLD) {
            return true
        }

        return thermal == ThermalSeverity.CRITICAL || memory == MemoryPressure.HIGH
    }

    /**
     * Recommended context window size based on device health.
     */
    fun getRecommendedContextSize(baseContextSize: Int = 4096): Int {
        return when {
            shouldForceFallback() -> 0
            monitorThermal() >= ThermalSeverity.SEVERE -> (baseContextSize / 4).coerceAtLeast(512)
            shouldThrottle() -> (baseContextSize / 2).coerceAtLeast(1024)
            else -> baseContextSize
        }
    }

    /**
     * Recommended max tokens for generation based on device health.
     */
    fun getRecommendedMaxTokens(baseMaxTokens: Int = 512): Int {
        return when {
            shouldForceFallback() -> 0
            monitorThermal() >= ThermalSeverity.SEVERE -> (baseMaxTokens / 4).coerceAtLeast(128)
            shouldThrottle() -> (baseMaxTokens / 2).coerceAtLeast(256)
            else -> baseMaxTokens
        }
    }
}
