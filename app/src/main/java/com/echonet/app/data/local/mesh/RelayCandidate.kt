package com.echonet.app.data.local.mesh

import com.echonet.app.data.model.NodeRole

/**
 * Encapsulates candidate peer metrics for MANET forwarding decisions.
 */
data class RelayCandidate(
    val echoNetNodeId: String,
    val peerIp: String,
    val isDirectDestination: Boolean,
    val lastSeenMs: Long = System.currentTimeMillis(),
    val batteryPercent: Int? = null,
    val forwardedPacketCount: Int = 0,
    val failedForwardCount: Int = 0,
    val signalStrength: Int? = null,
    val queueLoad: Int? = null,
    val trustScore: Double? = null,
    val role: NodeRole? = null
) {
    /**
     * Calculates routing suitability score.
     * Higher score indicates higher forwarding preference.
     * Direct destination always receives top priority (+1000.0).
     */
    fun calculateScore(): Double {
        if (isDirectDestination) {
            return DIRECT_DESTINATION_SCORE + (signalStrength ?: 0)
        }

        // Critical battery rejection: below 15% cannot act as relay
        if (batteryPercent != null && batteryPercent < CRITICAL_BATTERY_THRESHOLD) {
            return -100.0
        }

        var score = 0.0

        // Role preferences
        when (role) {
            NodeRole.GATEWAY -> score += 30.0
            NodeRole.RELAY -> score += 20.0
            NodeRole.ENDPOINT -> score += 5.0
            null -> score += 5.0
        }

        // Battery levels (>50% +15, 20-50% +5, <20% -30)
        val battery = batteryPercent ?: 50
        when {
            battery > 50 -> score += 15.0
            battery >= 20 -> score += 5.0
            else -> score -= 30.0
        }

        // Signal strength (> -65dBm +15, -65 to -80 +5, < -80 -10)
        val signal = signalStrength ?: -70
        when {
            signal > -65 -> score += 15.0
            signal >= -80 -> score += 5.0
            else -> score -= 10.0
        }

        // Reliability history
        val total = forwardedPacketCount + failedForwardCount
        if (total > 0) {
            val reliability = forwardedPacketCount.toDouble() / total
            score += reliability * 10.0
        }

        return score
    }

    /**
     * Determines whether this candidate is eligible to relay a packet.
     * Rejects if battery < 15% or score <= 0 (unless direct destination or broadcast emergency).
     */
    fun isEligible(isBroadcast: Boolean = false, isEmergency: Boolean = false): Boolean {
        if (isDirectDestination) return true
        if (isBroadcast && isEmergency) {
            // For broadcast emergencies (e.g. SOS), low battery relays still participate if > 5%
            return (batteryPercent ?: 50) >= 5
        }
        if (batteryPercent != null && batteryPercent < CRITICAL_BATTERY_THRESHOLD) {
            return false
        }
        return calculateScore() > 0.0
    }

    companion object {
        const val DIRECT_DESTINATION_SCORE = 1000.0
        const val CRITICAL_BATTERY_THRESHOLD = 15
    }
}
