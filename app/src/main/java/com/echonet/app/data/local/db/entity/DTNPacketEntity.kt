package com.echonet.app.data.local.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.echonet.app.data.model.PacketStatus
import com.echonet.app.data.model.Priority

@Entity(tableName = "dtn_packets")
data class DTNPacketEntity(
    @PrimaryKey
    val packetId: String,
    val sourceNodeId: String,
    val destinationNodeId: String,
    val messageType: String = "TEXT",
    val priority: Priority,
    val createdAt: Long = System.currentTimeMillis(),
    val ttl: Long = 86400L,
    val expiresAt: Long = System.currentTimeMillis() + 86400000L,
    val hopCount: Int = 0,
    val maxHopCount: Int = 10,
    val ackRequired: Boolean = false,
    val retryCount: Int = 0,
    val maxRetries: Int = 10,
    val payload: String,
    val nonce: String = "",
    val protocolVersion: Int = 1,
    val status: PacketStatus = PacketStatus.QUEUED
) {
    val id: String get() = packetId
    val sourceId: String get() = sourceNodeId
    val destination: String get() = destinationNodeId
    val retries: Int get() = retryCount
}
