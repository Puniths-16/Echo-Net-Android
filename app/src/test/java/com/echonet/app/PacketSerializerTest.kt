package com.echonet.app

import com.echonet.app.data.local.mesh.PacketSerializer
import com.echonet.app.data.local.mesh.SerializationException
import com.echonet.app.data.model.DTNPacket
import com.echonet.app.data.model.Priority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.fail
import org.junit.Test
import java.util.UUID

class PacketSerializerTest {

    @Test
    fun testSerializeDeserializeRoundTrip() {
        val original = DTNPacket(
            packetId = "test-packet-1234",
            sourceNodeId = "02:00:00:AA:BB:CC",
            destinationNodeId = "02:00:00:11:22:33",
            messageType = "TEXT",
            priority = Priority.CRITICAL_SOS,
            createdAt = 1728345600000L,
            ttl = 3600L,
            hopCount = 1,
            maxHopCount = 5,
            ackRequired = true,
            retryCount = 0,
            payload = "EMERGENCY: MEDICAL ASSISTANCE NEEDED AT EVAC POINT 2",
            nonce = UUID.randomUUID().toString(),
            protocolVersion = 1
        )

        val serialized = PacketSerializer.serialize(original)
        assertNotNull(serialized)

        val restored = PacketSerializer.deserialize(serialized)
        assertEquals(original.packetId, restored.packetId)
        assertEquals(original.sourceNodeId, restored.sourceNodeId)
        assertEquals(original.destinationNodeId, restored.destinationNodeId)
        assertEquals(original.messageType, restored.messageType)
        assertEquals(original.priority, restored.priority)
        assertEquals(original.createdAt, restored.createdAt)
        assertEquals(original.ttl, restored.ttl)
        assertEquals(original.hopCount, restored.hopCount)
        assertEquals(original.maxHopCount, restored.maxHopCount)
        assertEquals(original.ackRequired, restored.ackRequired)
        assertEquals(original.retryCount, restored.retryCount)
        assertEquals(original.payload, restored.payload)
        assertEquals(original.nonce, restored.nonce)
        assertEquals(original.protocolVersion, restored.protocolVersion)
    }

    @Test
    fun testMalformedJsonRejection() {
        val malformedBytes = "{ not valid json at all :::".toByteArray(Charsets.UTF_8)
        try {
            PacketSerializer.deserialize(malformedBytes)
            fail("Expected SerializationException for malformed JSON")
        } catch (e: SerializationException) {
            // Expected
        }
    }

    @Test
    fun testMissingRequiredFieldRejection() {
        // Missing packetId
        val missingPacketId = """{"destinationNodeId":"node-2","payload":"hello"}""".toByteArray(Charsets.UTF_8)
        try {
            PacketSerializer.deserialize(missingPacketId)
            fail("Expected SerializationException for missing packetId")
        } catch (e: SerializationException) {
            // Expected
        }

        // Missing destinationNodeId
        val missingDest = """{"packetId":"p-1","payload":"hello"}""".toByteArray(Charsets.UTF_8)
        try {
            PacketSerializer.deserialize(missingDest)
            fail("Expected SerializationException for missing destinationNodeId")
        } catch (e: SerializationException) {
            // Expected
        }

        // Missing payload
        val missingPayload = """{"packetId":"p-1","destinationNodeId":"node-2"}""".toByteArray(Charsets.UTF_8)
        try {
            PacketSerializer.deserialize(missingPayload)
            fail("Expected SerializationException for missing payload")
        } catch (e: SerializationException) {
            // Expected
        }
    }
}
