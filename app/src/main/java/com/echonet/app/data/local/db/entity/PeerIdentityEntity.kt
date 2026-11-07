package com.echonet.app.data.local.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "peer_identities")
data class PeerIdentityEntity(
    @PrimaryKey
    val deviceId: String,
    val nodeName: String,
    val publicKey: ByteArray,
    val sessionKey: ByteArray? = null,
    val firstSeen: Long = System.currentTimeMillis(),
    val lastSeen: Long = System.currentTimeMillis(),
    val trusted: Boolean = false,
    val keyExchangeComplete: Boolean = false
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PeerIdentityEntity) return false
        return deviceId == other.deviceId
    }

    override fun hashCode(): Int = deviceId.hashCode()
}
