package com.echonet.app

import com.echonet.app.data.local.mesh.WifiDirectTransportManager
import com.echonet.app.data.local.mesh.WifiDirectTransportManager.Companion.PacketValidationResult
import com.echonet.app.data.model.DTNPacket
import com.echonet.app.data.model.PacketStatus
import com.echonet.app.data.model.Priority
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PacketValidationTest {

    @Test
    fun testExpiredPacketRejection() = runBlocking {
        val now = 1728345600000L
        val expiredPacket = DTNPacket(
            packetId = "packet-expired",
            sourceNodeId = "node-a",
            destinationNodeId = "node-b",
            payload = "Old message",
            createdAt = now - 100_000L, // 100 seconds ago
            ttl = 10L // TTL is only 10 seconds
        )

        val result = WifiDirectTransportManager.validatePacket(
            packet = expiredPacket,
            currentTime = now,
            localNodeId = "node-b",
            packetExists = { false }
        )

        assertTrue("Expected Dropped result for expired packet", result is PacketValidationResult.Dropped)
        val reason = (result as PacketValidationResult.Dropped).reason
        assertTrue("Expected reason to mention EXPIRED", reason.contains("EXPIRED"))
    }

    @Test
    fun testMaxHopExceededRejection() = runBlocking {
        val now = 1728345600000L
        val maxHopPacket = DTNPacket(
            packetId = "packet-max-hops",
            sourceNodeId = "node-a",
            destinationNodeId = "node-b",
            payload = "Looping packet",
            createdAt = now,
            ttl = 3600L,
            hopCount = 10,
            maxHopCount = 10
        )

        val result = WifiDirectTransportManager.validatePacket(
            packet = maxHopPacket,
            currentTime = now,
            localNodeId = "node-b",
            packetExists = { false }
        )

        assertTrue("Expected Dropped result for max hops exceeded", result is PacketValidationResult.Dropped)
        val reason = (result as PacketValidationResult.Dropped).reason
        assertTrue("Expected reason to mention MAX_HOPS_EXCEEDED", reason.contains("MAX_HOPS_EXCEEDED"))
    }

    @Test
    fun testDuplicatePacketRejection() = runBlocking {
        val now = 1728345600000L
        val packet = DTNPacket(
            packetId = "packet-duplicate-id",
            sourceNodeId = "node-a",
            destinationNodeId = "node-b",
            payload = "Duplicate test",
            createdAt = now,
            ttl = 3600L,
            hopCount = 0,
            maxHopCount = 5
        )

        val result = WifiDirectTransportManager.validatePacket(
            packet = packet,
            currentTime = now,
            localNodeId = "node-b",
            packetExists = { id -> id == "packet-duplicate-id" } // Pretend it exists in DB
        )

        assertTrue("Expected Dropped result for duplicate packet", result is PacketValidationResult.Dropped)
        val reason = (result as PacketValidationResult.Dropped).reason
        assertTrue("Expected reason to mention DUPLICATE_PACKET_ID", reason.contains("DUPLICATE_PACKET_ID"))
    }

    @Test
    fun testValidPacketForLocalNodeMarksDelivered() = runBlocking {
        val now = 1728345600000L
        val localPacket = DTNPacket(
            packetId = "packet-local",
            sourceNodeId = "node-a",
            destinationNodeId = "my-local-device-id",
            payload = "Hello self",
            createdAt = now,
            ttl = 3600L,
            hopCount = 0,
            maxHopCount = 5
        )

        val result = WifiDirectTransportManager.validatePacket(
            packet = localPacket,
            currentTime = now,
            localNodeId = "my-local-device-id",
            packetExists = { false }
        )

        assertTrue("Expected Valid result", result is PacketValidationResult.Valid)
        assertEquals(PacketStatus.DELIVERED, (result as PacketValidationResult.Valid).targetStatus)
    }

    @Test
    fun testValidPacketForRemoteNodeMarksStored() = runBlocking {
        val now = 1728345600000L
        val transitPacket = DTNPacket(
            packetId = "packet-transit",
            sourceNodeId = "node-a",
            destinationNodeId = "node-c-far-away",
            payload = "Forward me later",
            createdAt = now,
            ttl = 3600L,
            hopCount = 1,
            maxHopCount = 5
        )

        val result = WifiDirectTransportManager.validatePacket(
            packet = transitPacket,
            currentTime = now,
            localNodeId = "node-b-intermediate",
            packetExists = { false }
        )

        assertTrue("Expected Valid result", result is PacketValidationResult.Valid)
        assertEquals(PacketStatus.STORED, (result as PacketValidationResult.Valid).targetStatus)
    }
}
