package com.echonet.app.data.local.ai

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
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
    LOW,        // Plenty of free RAM
    MODERATE,   // Getting tight — reduce batch sizes
    HIGH,       // Critically low — force fallback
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
 * and recommends throttling or forced fallback to protect the device
 * during inference in disaster environments.
 *
 * Disaster mode reliability is more important than maximum intelligence.
 */
@Singleton
class AiRuntimeGuard @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "AiRuntimeGuard"

        /** Maximum time (ms) an inference job is allowed to run before being killed. */
        const val MAX_INFERENCE_TIMEOUT_MS = 60_000L

        /** Battery level below which inference is discouraged. */
        private const val LOW_BATTERY_THRESHOLD = 15

        /** Battery level below which inference is blocked entirely. */
        private const val CRITICAL_BATTERY_THRESHOLD = 5

        /** Battery temperature (tenths °C) above which throttling kicks in. */
        private const val THERMAL_MODERATE_THRESHOLD = 380  // 38.0°C
        private const val THERMAL_SEVERE_THRESHOLD = 420    // 42.0°C
        private const val THERMAL_CRITICAL_THRESHOLD = 450  // 45.0°C

        /** Free memory (MB) thresholds. */
        private const val MEMORY_MODERATE_THRESHOLD_MB = 256
        private const val MEMORY_HIGH_THRESHOLD_MB = 128
    }

    /**
     * Reads the current battery status from the system.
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
     * Evaluates thermal severity from battery temperature.
     */
    fun monitorThermal(): ThermalSeverity {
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
     * Returns true if inference should be throttled (reduced context/token rate).
     */
    fun shouldThrottle(): Boolean {
        val thermal = monitorThermal()
        val memory = monitorMemory()
        val battery = monitorBattery()

        return thermal >= ThermalSeverity.MODERATE ||
                memory >= MemoryPressure.MODERATE ||
                (!battery.isCharging && battery.level < LOW_BATTERY_THRESHOLD)
    }

    /**
     * Returns true if the AI runtime should be completely bypassed
     * in favor of the EmergencyFallbackEngine.
     */
    fun shouldForceFallback(): Boolean {
        val thermal = monitorThermal()
        val memory = monitorMemory()
        val battery = monitorBattery()

        return thermal == ThermalSeverity.CRITICAL ||
                memory == MemoryPressure.HIGH ||
                (!battery.isCharging && battery.level < CRITICAL_BATTERY_THRESHOLD)
    }

    /**
     * Recommended context window size based on current device health.
     * Reduces context to conserve memory and thermal budget.
     */
    fun getRecommendedContextSize(baseContextSize: Int = 1024): Int {
        return when {
            shouldForceFallback() -> 0
            monitorThermal() >= ThermalSeverity.SEVERE -> baseContextSize / 4
            shouldThrottle() -> baseContextSize / 2
            else -> baseContextSize
        }
    }

    /**
     * Recommended max tokens for generation based on device health.
     */
    fun getRecommendedMaxTokens(baseMaxTokens: Int = 1024): Int {
        return when {
            shouldForceFallback() -> 0
            monitorThermal() >= ThermalSeverity.SEVERE -> baseMaxTokens / 4
            shouldThrottle() -> baseMaxTokens / 2
            else -> baseMaxTokens
        }
    }
}
