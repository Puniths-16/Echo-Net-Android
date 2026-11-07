package com.echonet.app.data.local.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.echonet.app.data.model.NodeRole
import com.echonet.app.data.model.NodeState

@Entity(tableName = "mesh_nodes")
data class MeshNodeEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val distance: Double = 0.0,
    val signalStrength: Int = 0,
    val battery: Int = 0,
    val hopCount: Int = 0,
    val role: NodeRole = NodeRole.ENDPOINT,
    val lastSeen: Long = System.currentTimeMillis(),
    val isGateway: Boolean = false,
    val lat: Double? = null,
    val lng: Double? = null,
    val publicKey: ByteArray? = null,
    val capabilities: List<String> = emptyList(),
    val state: NodeState = NodeState.UNKNOWN
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MeshNodeEntity) return false
        return id == other.id
    }

    override fun hashCode(): Int = id.hashCode()
}
