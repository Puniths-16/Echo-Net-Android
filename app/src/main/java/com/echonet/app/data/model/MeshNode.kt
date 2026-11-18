package com.echonet.app.data.model

data class MeshNode(
    val id: String,
    val name: String,
    val distance: Double,
    val signalStrength: Int,
    val battery: Int,
    val hopCount: Int,
    val role: NodeRole,
    val lastSeen: Long,
    val isGateway: Boolean,
    val lat: Double? = null,
    val lng: Double? = null,
    val state: NodeState = NodeState.UNKNOWN,
    val capabilities: List<String> = emptyList(),
    val isRescueTeam: Boolean = false
)
