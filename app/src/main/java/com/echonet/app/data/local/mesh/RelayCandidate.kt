package com.echonet.app.data.local.mesh

/**
 * Encapsulates candidate peer metrics for forwarding decisions.
 *
 * In Phase 4, deterministic forwarding uses only [isDirectDestination] = true.
 * In Phase 7, scoring weights will be applied across the populated telemetry dimensions.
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
    val trustScore: Double? = null
)
