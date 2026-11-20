package com.echonet.app.data.local.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.echonet.app.data.model.DTNPacket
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

fun DTNPacket.toEntity(status: PacketStatus = this.status): DTNPacketEntity {
    val rawTtlMs = if (ttl < 10_000_000L) ttl * 1000L else ttl
    val isSos = messageType == com.echonet.app.data.local.mesh.PacketForwardingEngine.MESSAGE_TYPE_SOS
    val effectiveTtlSeconds = if (isSos && ttl > 0L) {
        minOf(ttl, com.echonet.app.data.local.mesh.PacketForwardingEngine.SOS_TTL_SECONDS)
    } else {
        ttl
    }
    val effectiveTtlMs = if (isSos && rawTtlMs > 0L) {
        minOf(rawTtlMs, com.echonet.app.data.local.mesh.PacketForwardingEngine.SOS_TTL_MS)
    } else {
        rawTtlMs
    }
    return DTNPacketEntity(
        packetId = packetId,
        sourceNodeId = sourceNodeId,
        destinationNodeId = destinationNodeId,
        messageType = messageType,
        priority = priority,
        createdAt = createdAt,
        ttl = effectiveTtlSeconds,
        expiresAt = createdAt + effectiveTtlMs,
        hopCount = hopCount,
        maxHopCount = maxHopCount,
        ackRequired = ackRequired,
        retryCount = retryCount,
        maxRetries = 10,
        payload = payload,
        nonce = nonce,
        protocolVersion = protocolVersion,
        status = status
    )
}

fun DTNPacketEntity.toPacket(): DTNPacket = DTNPacket(
    packetId = packetId,
    sourceNodeId = sourceNodeId,
    destinationNodeId = destinationNodeId,
    messageType = messageType,
    priority = priority,
    createdAt = createdAt,
    ttl = ttl,
    hopCount = hopCount,
    maxHopCount = maxHopCount,
    ackRequired = ackRequired,
    retryCount = retryCount,
    payload = payload,
    nonce = nonce,
    protocolVersion = protocolVersion,
    status = status
)
