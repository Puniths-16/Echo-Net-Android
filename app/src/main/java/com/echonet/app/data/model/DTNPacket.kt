package com.echonet.app.data.model

import java.util.UUID

data class DTNPacket(
    val packetId: String = UUID.randomUUID().toString(),
    val sourceNodeId: String = "",
    val destinationNodeId: String,
    val messageType: String = "TEXT",
    val priority: Priority = Priority.NORMAL,
    val createdAt: Long = System.currentTimeMillis(),
    val ttl: Long = 86400L,
    val hopCount: Int = 0,
    val maxHopCount: Int = 10,
    val ackRequired: Boolean = false,
    val retryCount: Int = 0,
    val payload: String,
    val nonce: String = UUID.randomUUID().toString(),
    val protocolVersion: Int = 1,
    val status: PacketStatus = PacketStatus.QUEUED
) {
    val id: String get() = packetId
    val destination: String get() = destinationNodeId
    val retries: Int get() = retryCount
}
