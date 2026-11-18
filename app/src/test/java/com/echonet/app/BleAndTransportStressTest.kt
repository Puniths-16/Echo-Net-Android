package com.echonet.app

import com.echonet.app.data.local.db.entity.MeshNodeEntity
import com.echonet.app.data.local.mesh.FramingException
import com.echonet.app.data.local.mesh.PacketFraming
import com.echonet.app.data.local.mesh.PacketSerializer
import com.echonet.app.data.local.mesh.WifiDirectTransportManager
import com.echonet.app.data.local.mesh.ble.BleBeaconPayload
import com.echonet.app.data.local.mesh.ble.BleCapabilities
import com.echonet.app.data.local.mesh.ble.BlePeerAgingEngine
import com.echonet.app.data.model.DTNPacket
import com.echonet.app.data.model.NodeRole
import com.echonet.app.data.model.NodeState
import com.echonet.app.data.model.Priority
import com.echonet.app.data.model.TransportState
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.net.Socket
import javax.inject.Provider

/**
 * Empirical Adversarial Challenger Test Suite for Milestone M2 BLE & Transport Subsystem.
 *
 * Stress-tests:
 * 1. BleBeaconPayload: Corrupt versions, truncated arrays, extra bytes, null inputs, and shortId edge cases.
 * 2. BlePeerAgingEngine: Exact threshold boundaries (29999 vs 30000ms, 59999 vs 60000ms), and clock drift / future timestamps.
 * 3. PacketFraming: Corrupt magic bytes (0x45 0x00), length field > 65536, and truncated streams.
 * 4. WifiDirectTransportManager: Concurrency, multi-peer socket lifecycle, atomic removal, and closed-socket guards.
 */
class BleAndTransportStressTest {

    // =========================================================================
    // 1. BleBeaconPayload Adversarial Challenges
    // =========================================================================

    @Test
    fun testBleBeaconPayloadCorruptVersionsRejected() {
        val validShortId = byteArrayOf(0x1A, 0x2B, 0x3C, 0x4D)
        val validBitmask: Byte = 0x03

        val corruptVersions = listOf(
            0x00.toByte(),
            0x02.toByte(),
            0x03.toByte(),
            0x7F.toByte(),
            0xFF.toByte() // -1 signed
        )

        for (version in corruptVersions) {
            val corruptPacket = ByteArray(6)
            corruptPacket[0] = version
            System.arraycopy(validShortId, 0, corruptPacket, 1, 4)
            corruptPacket[5] = validBitmask

            val parsed = BleBeaconPayload.parse(corruptPacket)
            assertNull("Corrupt protocol version 0x%02X must be rejected (return null)".format(version), parsed)
        }
    }

    @Test
    fun testBleBeaconPayloadTruncatedByteArraysRejected() {
        // Less than 6 bytes must return null unconditionally
        for (size in 0 until 6) {
            val truncated = ByteArray(size) { 0x01 }
            val parsed = BleBeaconPayload.parse(truncated)
            assertNull("Truncated byte array of size $size must return null", parsed)
        }
    }

    @Test
    fun testBleBeaconPayloadNullInputSafe() {
        val parsed = BleBeaconPayload.parse(null)
        assertNull("Null input to parse() must safely return null without throwing", parsed)
    }

    @Test
    fun testBleBeaconPayloadExtraBytesTolerated() {
        // BLE legacy advertising or manufacturer data may contain trailing padding or data.
        // The parser should safely parse the 6-byte header and ignore extra bytes without buffer overflow.
        val basePayload = byteArrayOf(0x01, 0x1A, 0x2B, 0x3C, 0x4D, 0x0B) // wifiDirect + relay + crisisMode
        val sizes = listOf(7, 8, 16, 31, 64, 128)

        for (size in sizes) {
            val extended = ByteArray(size)
            System.arraycopy(basePayload, 0, extended, 0, 6)
            // Fill trailing with junk
            for (i in 6 until size) {
                extended[i] = 0xAA.toByte()
            }

            val parsed = BleBeaconPayload.parse(extended)
            assertNotNull("Payload with extra bytes (size $size) must parse successfully", parsed)
            assertEquals(0x01.toByte(), parsed!!.version)
            assertEquals("1A2B3C4D", parsed.shortId)
            assertTrue(parsed.capabilities.wifiDirect)
            assertTrue(parsed.capabilities.relay)
            assertTrue(parsed.capabilities.crisisMode)
            assertFalse(parsed.capabilities.batterySaver)
        }
    }

    @Test
    fun testBleBeaconPayloadShortIdAllZeros() {
        val payload = BleBeaconPayload(
            version = BleBeaconPayload.PROTOCOL_VERSION,
            shortId = "00000000",
            capabilities = BleCapabilities(relay = true)
        )
        val bytes = payload.toByteArray()
        assertEquals(6, bytes.size)
        assertEquals(0x00.toByte(), bytes[1])
        assertEquals(0x00.toByte(), bytes[2])
        assertEquals(0x00.toByte(), bytes[3])
        assertEquals(0x00.toByte(), bytes[4])

        val parsed = BleBeaconPayload.parse(bytes)
        assertNotNull(parsed)
        assertEquals("00000000", parsed!!.shortId)
        assertTrue(parsed.capabilities.relay)
    }

    @Test
    fun testBleBeaconPayloadShortIdAllOnes() {
        val payload = BleBeaconPayload(
            version = BleBeaconPayload.PROTOCOL_VERSION,
            shortId = "FFFFFFFF",
            capabilities = BleCapabilities(gateway = true)
        )
        val bytes = payload.toByteArray()
        assertEquals(6, bytes.size)
        assertEquals(0xFF.toByte(), bytes[1])
        assertEquals(0xFF.toByte(), bytes[2])
        assertEquals(0xFF.toByte(), bytes[3])
        assertEquals(0xFF.toByte(), bytes[4])

        val parsed = BleBeaconPayload.parse(bytes)
        assertNotNull(parsed)
        assertEquals("FFFFFFFF", parsed!!.shortId)
        assertTrue(parsed.capabilities.gateway)
    }

    @Test
    fun testBleBeaconPayloadShortIdCaseNormalization() {
        // Lowercase hex input in constructor
        val payloadLower = BleBeaconPayload(
            version = BleBeaconPayload.PROTOCOL_VERSION,
            shortId = "deadbeef",
            capabilities = BleCapabilities(wifiDirect = true)
        )
        val bytes = payloadLower.toByteArray()
        val parsed = BleBeaconPayload.parse(bytes)
        assertNotNull(parsed)
        // Parsed output must be uppercase normalized
        assertEquals("DEADBEEF", parsed!!.shortId)

        // Mixed case
        val payloadMixed = BleBeaconPayload(
            version = BleBeaconPayload.PROTOCOL_VERSION,
            shortId = "a1B2c3D4",
            capabilities = BleCapabilities(wifiDirect = true)
        )
        val parsedMixed = BleBeaconPayload.parse(payloadMixed.toByteArray())
        assertEquals("A1B2C3D4", parsedMixed!!.shortId)
    }

    @Test
    fun testBleBeaconPayloadShortIdColonsAndPadding() {
        // Short ID formatted with MAC-style colons
        val bytesWithColons = BleBeaconPayload.hexStringToByteArray("AA:BB:CC:DD")
        assertEquals(4, bytesWithColons.size)
        assertEquals("AABBCCDD", BleBeaconPayload.byteArrayToHexString(bytesWithColons))

        // Short ID shorter than 8 characters gets left-padded with zeros
        val shortBytes = BleBeaconPayload.hexStringToByteArray("1234")
        assertEquals(4, shortBytes.size)
        assertEquals("00001234", BleBeaconPayload.byteArrayToHexString(shortBytes))
    }

    @Test
    fun testBleBeaconPayloadNonHexHandling() {
        // Parsing wire bytes is ALWAYS safe because raw bytes map directly to hex chars via %02X
        val arbitraryWireBytes = byteArrayOf(0x01, 0x80.toByte(), 0x90.toByte(), 0xA5.toByte(), 0xFE.toByte(), 0x01)
        val parsed = BleBeaconPayload.parse(arbitraryWireBytes)
        assertNotNull(parsed)
        assertEquals("8090A5FE", parsed!!.shortId)

        // hexStringToByteArray with non-hex characters throws NumberFormatException
        try {
            BleBeaconPayload.hexStringToByteArray("ZZZZZZZZ")
            fail("Expected NumberFormatException for non-hex characters")
        } catch (_: NumberFormatException) {
            // Expected
        }
    }

    @Test
    fun testBleCapabilitiesReservedBitsMaskedOut() {
        // Bits 6..7 are reserved. Verify they do not corrupt known flags (bits 0..5).
        val maskWithReservedBits: Byte = 0xFF.toByte() // all bits set
        val caps = BleCapabilities.fromBitmask(maskWithReservedBits)
        assertTrue(caps.wifiDirect)
        assertTrue(caps.relay)
        assertTrue(caps.batterySaver)
        assertTrue(caps.crisisMode)
        assertTrue(caps.gateway)
        assertTrue(caps.rescueTeam)

        // Serializing back masks out reserved bits 6..7 (0x3F)
        val serializedMask = caps.toBitmask()
        assertEquals(0x3F.toByte(), serializedMask)
    }

    // =========================================================================
    // 2. BlePeerAgingEngine Boundary & Clock Drift Adversarial Challenges
    // =========================================================================

    @Test
    fun testAgingExactThresholdAt30Seconds() {
        val now = 1_700_000_100_000L

        // 1. Exactly 29,999 ms (1ms before stale threshold): Active
        val stateAt29999Discovered = BlePeerAgingEngine.evaluateNodeState(
            currentState = NodeState.DISCOVERED,
            lastSeen = now - 29_999L,
            currentTime = now
        )
        assertEquals("At 29999ms elapsed, DISCOVERED must be preserved", NodeState.DISCOVERED, stateAt29999Discovered)

        val stateAt29999Connected = BlePeerAgingEngine.evaluateNodeState(
            currentState = NodeState.CONNECTED,
            lastSeen = now - 29_999L,
            currentTime = now
        )
        assertEquals("At 29999ms elapsed, CONNECTED must be preserved", NodeState.CONNECTED, stateAt29999Connected)

        // 2. Exactly 30,000 ms (exact stale threshold): Transitions to DEGRADED
        val stateAt30000 = BlePeerAgingEngine.evaluateNodeState(
            currentState = NodeState.DISCOVERED,
            lastSeen = now - 30_000L,
            currentTime = now
        )
        assertEquals("At exact 30000ms threshold, must transition to DEGRADED", NodeState.DEGRADED, stateAt30000)

        val stateAt30000Connected = BlePeerAgingEngine.evaluateNodeState(
            currentState = NodeState.CONNECTED,
            lastSeen = now - 30_000L,
            currentTime = now
        )
        assertEquals("At exact 30000ms threshold, CONNECTED must degrade to DEGRADED", NodeState.DEGRADED, stateAt30000Connected)

        // 3. Exactly 30,001 ms: Stale
        val stateAt30001 = BlePeerAgingEngine.evaluateNodeState(
            currentState = NodeState.DISCOVERED,
            lastSeen = now - 30_001L,
            currentTime = now
        )
        assertEquals("At 30001ms elapsed, must be DEGRADED", NodeState.DEGRADED, stateAt30001)
    }

    @Test
    fun testAgingExactThresholdAt60Seconds() {
        val now = 1_700_000_100_000L

        // 1. Exactly 59,999 ms (1ms before offline threshold): Stays DEGRADED
        val stateAt59999 = BlePeerAgingEngine.evaluateNodeState(
            currentState = NodeState.DEGRADED,
            lastSeen = now - 59_999L,
            currentTime = now
        )
        assertEquals("At 59999ms elapsed, must stay DEGRADED", NodeState.DEGRADED, stateAt59999)

        // 2. Exactly 60,000 ms (exact offline threshold): Transitions to OFFLINE
        val stateAt60000 = BlePeerAgingEngine.evaluateNodeState(
            currentState = NodeState.DEGRADED,
            lastSeen = now - 60_000L,
            currentTime = now
        )
        assertEquals("At exact 60000ms threshold, must transition to OFFLINE", NodeState.OFFLINE, stateAt60000)

        // 3. Exactly 60,001 ms: OFFLINE
        val stateAt60001 = BlePeerAgingEngine.evaluateNodeState(
            currentState = NodeState.DEGRADED,
            lastSeen = now - 60_001L,
            currentTime = now
        )
        assertEquals("At 60001ms elapsed, must be OFFLINE", NodeState.OFFLINE, stateAt60001)
    }

    @Test
    fun testAgingClockDriftAndFutureTimestamps() {
        val now = 1_700_000_100_000L

        // Case A: lastSeen is in the future by 1s (now < lastSeen due to NTP drift or peer clock skew)
        val future1s = now + 1_000L
        val stateFutureConnected = BlePeerAgingEngine.evaluateNodeState(
            currentState = NodeState.CONNECTED,
            lastSeen = future1s,
            currentTime = now
        )
        assertEquals("Future lastSeen (now < lastSeen) must preserve CONNECTED", NodeState.CONNECTED, stateFutureConnected)

        val stateFutureDiscovered = BlePeerAgingEngine.evaluateNodeState(
            currentState = NodeState.DISCOVERED,
            lastSeen = future1s,
            currentTime = now
        )
        assertEquals("Future lastSeen (now < lastSeen) must preserve DISCOVERED", NodeState.DISCOVERED, stateFutureDiscovered)

        // Case B: Large clock step backwards (e.g. 1 hour NTP sync rollback)
        val future1Hour = now + 3_600_000L
        val stateFutureHour = BlePeerAgingEngine.evaluateNodeState(
            currentState = NodeState.DISCOVERED,
            lastSeen = future1Hour,
            currentTime = now
        )
        assertEquals("Large negative elapsed must not throw and must evaluate as active", NodeState.DISCOVERED, stateFutureHour)

        // Case C: Exact equality (currentTime == lastSeen, elapsed = 0)
        val stateExactNow = BlePeerAgingEngine.evaluateNodeState(
            currentState = NodeState.CONNECTED,
            lastSeen = now,
            currentTime = now
        )
        assertEquals("Exact match (elapsed = 0) must retain CONNECTED", NodeState.CONNECTED, stateExactNow)

        // Case D: Extreme past (lastSeen = 0L)
        val stateEpoch = BlePeerAgingEngine.evaluateNodeState(
            currentState = NodeState.CONNECTED,
            lastSeen = 0L,
            currentTime = now
        )
        assertEquals("Epoch lastSeen (0L) must evaluate to OFFLINE", NodeState.OFFLINE, stateEpoch)
    }

    @Test
    fun testAgingConstantsIntegrity() {
        assertEquals(10_000L, BlePeerAgingEngine.EVALUATION_INTERVAL_MS)
        assertEquals(30_000L, BlePeerAgingEngine.STALE_THRESHOLD_MS)
        assertEquals(60_000L, BlePeerAgingEngine.OFFLINE_THRESHOLD_MS)
        assertEquals(300_000L, BlePeerAgingEngine.PURGE_THRESHOLD_MS)
    }

    // =========================================================================
    // 3. PacketFraming Adversarial Challenges
    // =========================================================================

    @Test
    fun testFramingCorruptMagicByteCombinations() {
        val payload = "TEST_PAYLOAD".toByteArray(Charsets.UTF_8)
        val validFrame = PacketFraming.encodeFrame(payload)

        // Case 1: Corrupt byte 2 (0x45 0x00)
        val corrupt2 = validFrame.clone()
        corrupt2[1] = 0x00
        try {
            PacketFraming.decodeFrame(corrupt2)
            fail("Expected FramingException for magic 0x45 0x00 in decodeFrame")
        } catch (e: FramingException) {
            assertTrue("Exception message must indicate magic bytes", e.message?.contains("magic") == true)
        }

        try {
            PacketFraming.readFrame(ByteArrayInputStream(corrupt2))
            fail("Expected FramingException for magic 0x45 0x00 in readFrame")
        } catch (e: FramingException) {
            assertTrue("Exception message must mention magic byte 2", e.message?.contains("magic byte 2") == true)
        }

        // Case 2: Corrupt byte 1 (0x00 0x43)
        val corrupt1 = validFrame.clone()
        corrupt1[0] = 0x00
        try {
            PacketFraming.decodeFrame(corrupt1)
            fail("Expected FramingException for magic 0x00 0x43 in decodeFrame")
        } catch (e: FramingException) {
            assertTrue(e.message?.contains("magic") == true)
        }

        try {
            PacketFraming.readFrame(ByteArrayInputStream(corrupt1))
            fail("Expected FramingException for magic 0x00 0x43 in readFrame")
        } catch (e: FramingException) {
            assertTrue("Exception message must mention magic byte 1", e.message?.contains("magic byte 1") == true)
        }

        // Case 3: Both bytes corrupt (0xFF 0xFF)
        val corruptBoth = validFrame.clone()
        corruptBoth[0] = 0xFF.toByte()
        corruptBoth[1] = 0xFF.toByte()
        try {
            PacketFraming.readFrame(ByteArrayInputStream(corruptBoth))
            fail("Expected FramingException for magic 0xFF 0xFF in readFrame")
        } catch (e: FramingException) {
            assertTrue(e.message?.contains("magic") == true)
        }
    }

    @Test
    fun testFramingZeroLengthPayload() {
        val emptyPayload = ByteArray(0)
        val encoded = PacketFraming.encodeFrame(emptyPayload)
        assertEquals(PacketFraming.HEADER_SIZE, encoded.size)

        val decoded = PacketFraming.decodeFrame(encoded)
        assertEquals(0, decoded.size)

        val read = PacketFraming.readFrame(ByteArrayInputStream(encoded))
        assertEquals(0, read.size)
    }

    @Test
    fun testFramingExactMaxPayloadBoundary() {
        // Max payload is 65536 bytes (64 KB)
        val maxPayload = ByteArray(PacketFraming.MAX_PAYLOAD_SIZE) { 0x42 }
        val encoded = PacketFraming.encodeFrame(maxPayload)
        assertEquals(PacketFraming.HEADER_SIZE + PacketFraming.MAX_PAYLOAD_SIZE, encoded.size)

        val decoded = PacketFraming.decodeFrame(encoded)
        assertEquals(PacketFraming.MAX_PAYLOAD_SIZE, decoded.size)

        val read = PacketFraming.readFrame(ByteArrayInputStream(encoded))
        assertEquals(PacketFraming.MAX_PAYLOAD_SIZE, read.size)
    }

    @Test
    fun testFramingOversizedLengthRejection() {
        // 1. encodeFrame with 65537 bytes must throw IllegalArgumentException
        val oversizedPayload = ByteArray(PacketFraming.MAX_PAYLOAD_SIZE + 1)
        try {
            PacketFraming.encodeFrame(oversizedPayload)
            fail("encodeFrame must throw IllegalArgumentException for payload > 65536")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        // 2. decodeFrame with length header = 65537
        val frameExceedingMax = ByteArray(PacketFraming.HEADER_SIZE)
        frameExceedingMax[0] = PacketFraming.MAGIC_BYTE_1
        frameExceedingMax[1] = PacketFraming.MAGIC_BYTE_2
        frameExceedingMax[2] = PacketFraming.PROTOCOL_VERSION
        val length = 65537
        frameExceedingMax[3] = (length ushr 24).toByte()
        frameExceedingMax[4] = (length ushr 16).toByte()
        frameExceedingMax[5] = (length ushr 8).toByte()
        frameExceedingMax[6] = length.toByte()

        try {
            PacketFraming.decodeFrame(frameExceedingMax)
            fail("decodeFrame must throw FramingException for length > 65536")
        } catch (e: FramingException) {
            assertTrue(e.message?.contains("exceeds maximum") == true)
        }

        // 3. readFrame with length = 1,000,000 must reject BEFORE allocating buffer (OOM defense)
        val hugeLength = 1_000_000
        val frameHuge = ByteArray(PacketFraming.HEADER_SIZE)
        frameHuge[0] = PacketFraming.MAGIC_BYTE_1
        frameHuge[1] = PacketFraming.MAGIC_BYTE_2
        frameHuge[2] = PacketFraming.PROTOCOL_VERSION
        frameHuge[3] = (hugeLength ushr 24).toByte()
        frameHuge[4] = (hugeLength ushr 16).toByte()
        frameHuge[5] = (hugeLength ushr 8).toByte()
        frameHuge[6] = hugeLength.toByte()

        try {
            PacketFraming.readFrame(ByteArrayInputStream(frameHuge))
            fail("readFrame must reject oversized length before reading payload")
        } catch (e: FramingException) {
            assertTrue(e.message?.contains("exceeds maximum") == true)
        }
    }

    @Test
    fun testFramingTruncatedStreamHandling() {
        // Stream terminates at byte 0 (clean EOF)
        try {
            PacketFraming.readFrame(ByteArrayInputStream(byteArrayOf()))
            fail("Expected EOFException on empty stream")
        } catch (_: EOFException) {
            // Expected clean EOF
        }

        // Stream terminates after 1 byte (unexpected EOF during magic)
        try {
            PacketFraming.readFrame(ByteArrayInputStream(byteArrayOf(PacketFraming.MAGIC_BYTE_1)))
            fail("Expected EOFException after byte 1")
        } catch (e: EOFException) {
            assertTrue(e.message?.contains("magic byte 2") == true)
        }

        // Stream terminates after 2 bytes (unexpected EOF reading version)
        try {
            PacketFraming.readFrame(ByteArrayInputStream(byteArrayOf(PacketFraming.MAGIC_BYTE_1, PacketFraming.MAGIC_BYTE_2)))
            fail("Expected EOFException after byte 2")
        } catch (e: EOFException) {
            assertTrue(e.message?.contains("version byte") == true)
        }

        // Stream terminates mid-payload: header says 20 bytes, stream provides only 5
        val out = ByteArrayOutputStream()
        val dataOut = DataOutputStream(out)
        dataOut.writeByte(PacketFraming.MAGIC_BYTE_1.toInt())
        dataOut.writeByte(PacketFraming.MAGIC_BYTE_2.toInt())
        dataOut.writeByte(PacketFraming.PROTOCOL_VERSION.toInt())
        dataOut.writeInt(20) // expects 20 bytes
        dataOut.write(byteArrayOf(1, 2, 3, 4, 5)) // only 5 bytes provided
        dataOut.flush()

        try {
            PacketFraming.readFrame(ByteArrayInputStream(out.toByteArray()))
            fail("Expected EOFException when payload stream is truncated")
        } catch (_: EOFException) {
            // Expected
        }

        // decodeFrame on truncated frame bytes
        val truncatedFrame = out.toByteArray()
        try {
            PacketFraming.decodeFrame(truncatedFrame)
            fail("Expected FramingException for truncated frame byte array")
        } catch (e: FramingException) {
            assertTrue(e.message?.contains("Truncated payload") == true)
        }
    }

    // =========================================================================
    // 4. Transport Concurrency & Lifecycle Invariants
    // =========================================================================

    @Test
    fun testTransportMultiPeerIsolationAndAtomicEviction() {
        val dtnDao = PacketForwardingEngineTest.FakeDTNPacketDao()
        val researchDao = PacketForwardingEngineTest.FakeResearchLogDao()
        val identityManager = PacketForwardingEngineTest.FakeIdentityManager("local-node")

        val transport = WifiDirectTransportManager(
            dtnPacketDao = dtnDao,
            researchLogDao = researchDao,
            identityManager = identityManager,
            forwardingEngineProvider = Provider { throw IllegalStateException("Not needed") }
        )

        val socket1 = MultiPeerTransportTest.TestSocket()
        val socket2 = MultiPeerTransportTest.TestSocket()
        val job1 = Job()
        val job2 = Job()

        // Connect 2 peers
        transport.registerPeerForTesting("192.168.49.10", socket1, job1)
        transport.registerPeerForTesting("192.168.49.20", socket2, job2)

        assertEquals(2, transport.getConnectedPeersCount())
        assertEquals(TransportState.READY, transport.transportState.value)

        // Remove Peer 1
        transport.removePeerForTesting("192.168.49.10")

        // Peer 1 is removed, but Peer 2 must remain connected and transport state must remain READY
        assertFalse(transport.isPeerConnected("192.168.49.10"))
        assertTrue(transport.isPeerConnected("192.168.49.20"))
        assertEquals(1, transport.getConnectedPeersCount())
        assertEquals("Transport state must remain READY while at least one peer is connected", TransportState.READY, transport.transportState.value)

        // Remove Peer 2
        transport.removePeerForTesting("192.168.49.20")
        assertEquals(0, transport.getConnectedPeersCount())
        assertEquals("Transport state must become DISCONNECTED when last peer leaves", TransportState.DISCONNECTED, transport.transportState.value)
    }

    @Test
    fun testSendPacketToClosedSocketReturnsFalseSafely() = runBlocking {
        val dtnDao = PacketForwardingEngineTest.FakeDTNPacketDao()
        val researchDao = PacketForwardingEngineTest.FakeResearchLogDao()
        val identityManager = PacketForwardingEngineTest.FakeIdentityManager("local-node")

        val transport = WifiDirectTransportManager(
            dtnPacketDao = dtnDao,
            researchLogDao = researchDao,
            identityManager = identityManager,
            forwardingEngineProvider = Provider { throw IllegalStateException("Not needed") }
        )

        // Create a socket that is already closed
        val closedSocket = MultiPeerTransportTest.TestSocket(connected = false, closed = true)
        transport.registerPeerForTesting("192.168.49.99", closedSocket, Job())

        val packet = DTNPacket(
            packetId = "test-closed-socket",
            sourceNodeId = "local-node",
            destinationNodeId = "peer-dest",
            messageType = "DATA",
            priority = Priority.NORMAL,
            createdAt = System.currentTimeMillis(),
            ttl = 300,
            hopCount = 0,
            payload = "TEST"
        )

        val result = transport.sendPacketToPeer("192.168.49.99", packet)
        assertFalse("sendPacketToPeer on closed socket must return false without throwing", result)
    }
}
