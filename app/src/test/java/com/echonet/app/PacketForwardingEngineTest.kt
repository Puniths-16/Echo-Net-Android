package com.echonet.app

import com.echonet.app.data.local.db.dao.DTNPacketDao
import com.echonet.app.data.local.db.dao.ForwardingEventDao
import com.echonet.app.data.local.db.dao.ResearchLogDao
import com.echonet.app.data.local.db.entity.DTNPacketEntity
import com.echonet.app.data.local.db.entity.ForwardingEventEntity
import com.echonet.app.data.local.db.entity.ResearchLogEntity
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.local.mesh.PacketForwardingEngine
import com.echonet.app.data.local.mesh.RelayCandidate
import com.echonet.app.data.local.mesh.WifiDirectTransportManager
import com.echonet.app.data.model.DTNPacket
import com.echonet.app.data.model.PacketStatus
import com.echonet.app.data.model.Priority
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.UUID

class PacketForwardingEngineTest {

    private lateinit var dtnPacketDao: FakeDTNPacketDao
    private lateinit var forwardingEventDao: FakeForwardingEventDao
    private lateinit var researchLogDao: FakeResearchLogDao
    private lateinit var identityManager: FakeIdentityManager
    private lateinit var transportManager: FakeTransportManager
    private lateinit var engine: PacketForwardingEngine

    @Before
    fun setUp() {
        dtnPacketDao = FakeDTNPacketDao()
        forwardingEventDao = FakeForwardingEventDao()
        researchLogDao = FakeResearchLogDao()
        identityManager = FakeIdentityManager("node-b")
        transportManager = FakeTransportManager(dtnPacketDao, researchLogDao, identityManager)
        engine = PacketForwardingEngine(
            dtnPacketDao = dtnPacketDao,
            forwardingEventDao = forwardingEventDao,
            researchLogDao = researchLogDao,
            identityManager = identityManager,
            transportManager = transportManager
        )
        transportManager.customEngine = engine
    }

    @Test
    fun testHopIncrement() = runBlocking {
        val packet = createPacketEntity(
            packetId = "pkt-1",
            source = "node-a",
            dest = "node-c",
            hopCount = 1,
            maxHopCount = 5,
            status = PacketStatus.STORED
        )
        dtnPacketDao.insert(packet)

        val result = engine.forwardSinglePacket(packet, "192.168.49.3", "node-c")

        assertTrue("Forwarding should succeed", result)
        val sent = transportManager.lastSentPacket
        assertNotNull("Packet should be sent over transport", sent)
        assertEquals(2, sent!!.hopCount)
        assertEquals(2, dtnPacketDao.getById("pkt-1")!!.hopCount)
    }

    @Test
    fun testMaxHopRejection() = runBlocking {
        val packet = createPacketEntity(
            packetId = "pkt-max-hop",
            source = "node-a",
            dest = "node-c",
            hopCount = 4,
            maxHopCount = 5,
            status = PacketStatus.STORED
        )
        dtnPacketDao.insert(packet)

        val result = engine.forwardSinglePacket(packet, "192.168.49.3", "node-c")

        assertFalse("Forwarding must be rejected at max hops", result)
        assertNull("Packet should not be transmitted", transportManager.lastSentPacket)
        assertEquals(PacketStatus.FAILED, dtnPacketDao.getById("pkt-max-hop")!!.status)
        assertTrue(researchLogDao.logs.any { it.eventType == "PACKET_FAILED" })
    }

    @Test
    fun testTtlRejection() = runBlocking {
        val now = System.currentTimeMillis()
        val expiredPacket = createPacketEntity(
            packetId = "pkt-expired",
            source = "node-a",
            dest = "node-c",
            createdAt = now - 50_000L,
            ttl = 10L, // 10 seconds TTL -> expired 40s ago
            expiresAt = now - 40_000L,
            status = PacketStatus.STORED
        )
        dtnPacketDao.insert(expiredPacket)

        val result = engine.forwardSinglePacket(expiredPacket, "192.168.49.3", "node-c")

        assertFalse("Forwarding must reject expired packets", result)
        assertNull("Packet must not be sent over wire", transportManager.lastSentPacket)
        assertEquals(PacketStatus.EXPIRED, dtnPacketDao.getById("pkt-expired")!!.status)
        assertTrue(researchLogDao.logs.any { it.eventType == "PACKET_EXPIRED" })
    }

    @Test
    fun testForwardingConcurrencyGuard() = runBlocking {
        val packet = createPacketEntity(
            packetId = "pkt-concurrent",
            source = "node-a",
            dest = "node-c",
            status = PacketStatus.FORWARDING
        )
        dtnPacketDao.insert(packet)

        val result = engine.forwardSinglePacket(packet, "192.168.49.3", "node-c")

        assertFalse("Packets already in FORWARDING status must not be forwarded concurrently", result)
        assertNull(transportManager.lastSentPacket)
    }

    @Test
    fun testDirectDestinationForwarding() = runBlocking {
        val packet = createPacketEntity(
            packetId = "pkt-direct",
            source = "node-a",
            dest = "node-c",
            status = PacketStatus.STORED
        )
        dtnPacketDao.insert(packet)

        engine.registerPeerNodeId("192.168.49.3", "node-c")
        engine.onContactEstablished("node-c", "192.168.49.3")

        assertNotNull("Packet should be forwarded upon contact with direct destination", transportManager.lastSentPacket)
        assertEquals("pkt-direct", transportManager.lastSentPacket!!.packetId)
        assertEquals("node-c", transportManager.lastSentPacket!!.destinationNodeId)
    }

    @Test
    fun testMultiHopForwardingToRelayCandidate() = runBlocking {
        val packet = createPacketEntity(
            packetId = "pkt-multihop",
            source = "node-a",
            dest = "node-c",
            status = PacketStatus.STORED
        )
        dtnPacketDao.insert(packet)

        // Forward to intermediate relay node-d instead of direct destination node-c
        val result = engine.forwardSinglePacket(packet, "192.168.49.4", "node-d")

        assertTrue("Multi-hop forwarding to eligible relay node-d must succeed", result)
        val sent = transportManager.lastSentPacket
        assertNotNull("Packet should be transmitted over transport to relay", sent)
        assertEquals("pkt-multihop", sent!!.packetId)
        assertEquals("node-c", sent.destinationNodeId)
        assertEquals(1, sent.hopCount)
    }

    @Test
    fun testOriginatorLoopRejection() = runBlocking {
        val packet = createPacketEntity(
            packetId = "pkt-loop",
            source = "node-a",
            dest = "node-c",
            status = PacketStatus.STORED
        )
        dtnPacketDao.insert(packet)

        // Attempt forwarding back to packet originator (node-a)
        val result = engine.forwardSinglePacket(packet, "192.168.49.1", "node-a")

        assertFalse("Must never forward packet back to its original sender", result)
        assertNull(transportManager.lastSentPacket)
    }

    @Test
    fun testBroadcastPacketForwarding() = runBlocking {
        val packet = createPacketEntity(
            packetId = "pkt-broadcast-sos",
            source = "node-a",
            dest = "BROADCAST",
            priority = Priority.SOS,
            status = PacketStatus.STORED
        )
        dtnPacketDao.insert(packet)

        val result = engine.forwardSinglePacket(packet, "192.168.49.2", "node-b")

        assertTrue("Broadcast packet must be forwarded to connected peer node-b", result)
        val sent = transportManager.lastSentPacket
        assertNotNull(sent)
        assertEquals("BROADCAST", sent!!.destinationNodeId)
    }

    @Test
    fun testBroadcastDoesNotReflectToOriginator() = runBlocking {
        val packet = createPacketEntity(
            packetId = "pkt-broadcast-origin",
            source = "node-b",
            dest = "BROADCAST",
            status = PacketStatus.STORED
        )
        dtnPacketDao.insert(packet)

        val result = engine.forwardSinglePacket(packet, "192.168.49.2", "node-b")

        assertFalse("Broadcast packet must not be reflected back to originator node-b", result)
        assertNull(transportManager.lastSentPacket)
    }

    @Test
    fun testBroadcastToMultiplePeers() = runBlocking {
        // Register peer B and peer C
        engine.registerPeerNodeId("192.168.49.2", "node-b")
        engine.registerPeerNodeId("192.168.49.3", "node-c")

        val packet = createPacketEntity(
            packetId = "pkt-broadcast-multi",
            source = "node-a",
            dest = "BROADCAST",
            priority = Priority.SOS,
            status = PacketStatus.STORED
        )
        dtnPacketDao.insert(packet)

        val result = engine.forwardPacketToBestRelay(packet)

        assertTrue("Broadcast must succeed when peers are connected", result)
        assertEquals("Both peer B and peer C must receive the broadcast frame", 2, transportManager.sentPackets.size)
        val sentIps = transportManager.sentPackets.map { it.first }.toSet()
        assertTrue("Sent to peer B IP", sentIps.contains("192.168.49.2"))
        assertTrue("Sent to peer C IP", sentIps.contains("192.168.49.3"))
        assertTrue("Forwarding to peer B recorded", engine.hasForwardedToPeer("node-b", "pkt-broadcast-multi"))
        assertTrue("Forwarding to peer C recorded", engine.hasForwardedToPeer("node-c", "pkt-broadcast-multi"))

        // Hop counts for both transmitted frames must be 1 (incremented once from hopCount 0)
        assertEquals(1, transportManager.sentPackets[0].second.hopCount)
        assertEquals(1, transportManager.sentPackets[1].second.hopCount)

        // Secondary forwardPacketToBestRelay attempt must not re-transmit to already forwarded peers
        transportManager.sentPackets.clear()
        val secondAttempt = engine.forwardPacketToBestRelay(packet)
        assertFalse("Subsequent broadcast to already contacted peers should return false", secondAttempt)
        assertEquals("No duplicate frames should be transmitted on second attempt", 0, transportManager.sentPackets.size)
    }

    @Test
    fun testDelayedContactBroadcastDraining() = runBlocking {
        val now = System.currentTimeMillis()
        // Broadcast packet was previously forwarded to a peer, so status is FORWARDING in DTN persistence
        val broadcastPacket = createPacketEntity(
            packetId = "pkt-sos-delayed",
            source = "node-a",
            dest = "BROADCAST",
            priority = Priority.SOS,
            status = PacketStatus.FORWARDING,
            createdAt = now - 5000L,
            ttl = 86400L,
            expiresAt = now + 86400000L
        )
        dtnPacketDao.insert(broadcastPacket)

        // Querying forwardable packets for newly encountered node-rescue must retrieve the active FORWARDING broadcast
        val forwardable = dtnPacketDao.getForwardableToOrBroadcast("node-rescue", now)
        assertEquals("Forwardable query must include active FORWARDING broadcast packet", 1, forwardable.size)
        assertEquals("pkt-sos-delayed", forwardable[0].packetId)

        // Simulate contact established with delayed contact peer
        engine.registerPeerNodeId("192.168.49.10", "node-rescue")
        engine.onContactEstablished("node-rescue", "192.168.49.10")

        assertNotNull("Broadcast packet should be forwarded over transport to delayed contact", transportManager.lastSentPacket)
        assertEquals("pkt-sos-delayed", transportManager.lastSentPacket!!.packetId)
        assertEquals("BROADCAST", transportManager.lastSentPacket!!.destinationNodeId)
        assertTrue("Forwarding to delayed contact peer must be recorded", engine.hasForwardedToPeer("node-rescue", "pkt-sos-delayed"))

        // Subsequent contact event must not re-send the packet to node-rescue
        transportManager.sentPackets.clear()
        engine.onContactEstablished("node-rescue", "192.168.49.10")
        assertEquals("Already forwarded delayed contact peer must not be re-sent packet", 0, transportManager.sentPackets.size)
    }

    @Test
    fun testDuplicateSuppressionLru() = runBlocking {
        val packet = createPacketEntity(
            packetId = "pkt-dup-test",
            source = "node-a",
            dest = "node-c",
            status = PacketStatus.STORED
        )
        dtnPacketDao.insert(packet)

        val first = engine.forwardSinglePacket(packet, "192.168.49.3", "node-c")
        assertTrue(first)

        // Reset status to STORED to simulate re-queued packet with same packetId & nonce
        dtnPacketDao.updateStatus(packet.packetId, PacketStatus.STORED)
        val duplicateAttempt = engine.forwardSinglePacket(packet, "192.168.49.3", "node-c")
        assertFalse("Duplicate packet must be dropped by LRU cache", duplicateAttempt)
    }

    @Test
    fun testSuccessfulForwardRemainsForwarding() = runBlocking {
        val packet = createPacketEntity(
            packetId = "pkt-fwd-success",
            source = "node-a",
            dest = "node-c",
            status = PacketStatus.STORED
        )
        dtnPacketDao.insert(packet)
        transportManager.sendSuccess = true

        val result = engine.forwardSinglePacket(packet, "192.168.49.3", "node-c")

        assertTrue(result)
        val stored = dtnPacketDao.getById("pkt-fwd-success")!!
        assertEquals("Relay packet must stay FORWARDING until Phase 5 destination ACK", PacketStatus.FORWARDING, stored.status)
        assertTrue(researchLogDao.logs.any { it.eventType == "PACKET_FORWARDED_SUCCESS" })
    }

    @Test
    fun testFailedForwardReturnsStored() = runBlocking {
        val packet = createPacketEntity(
            packetId = "pkt-fwd-fail",
            source = "node-a",
            dest = "node-c",
            status = PacketStatus.STORED
        )
        dtnPacketDao.insert(packet)
        transportManager.sendSuccess = false

        val result = engine.forwardSinglePacket(packet, "192.168.49.3", "node-c")

        assertFalse(result)
        val stored = dtnPacketDao.getById("pkt-fwd-fail")!!
        assertEquals("Failed forward attempt must revert status back to STORED", PacketStatus.STORED, stored.status)
        assertEquals("Failed forward attempt must revert hopCount", packet.hopCount, stored.hopCount)
        assertTrue(researchLogDao.logs.any { it.eventType == "PACKET_FORWARDING_FAILED" })
    }

    @Test
    fun testHelloNotStored() = runBlocking {
        // Calling onHelloReceived should only register peer and not touch dtn_packets
        engine.onHelloReceived("192.168.49.3", "node-c")

        assertEquals(0, dtnPacketDao.packets.size)
        assertEquals("node-c", engine.getNodeForPeerIp("192.168.49.3"))
        assertEquals("192.168.49.3", engine.getPeerIpForNode("node-c"))
    }

    @Test
    fun testHelloNotForwarded() = runBlocking {
        val now = System.currentTimeMillis()
        val forwardable = dtnPacketDao.getForwardableTo("node-c", now)
        assertTrue("No packets to forward initially", forwardable.isEmpty())

        engine.sendHello("192.168.49.3")
        assertTrue("HELLO packet was sent", researchLogDao.logs.any { it.eventType == "HELLO_SENT" })

        // Ensure HELLO was not added to the forwardable queue
        val forwardableAfter = dtnPacketDao.getForwardableTo("node-c", now)
        assertTrue("HELLO must never enter DTN forwardable queue", forwardableAfter.isEmpty())
    }

    @Test
    fun testStartupRecovery() = runBlocking {
        val stuckPacket1 = createPacketEntity("pkt-stuck-1", "node-a", "node-c", status = PacketStatus.FORWARDING)
        val stuckPacket2 = createPacketEntity("pkt-stuck-2", "node-a", "node-c", status = PacketStatus.FORWARDING)
        val normalPacket = createPacketEntity("pkt-normal", "node-a", "node-c", status = PacketStatus.STORED)

        dtnPacketDao.insert(stuckPacket1)
        dtnPacketDao.insert(stuckPacket2)
        dtnPacketDao.insert(normalPacket)

        engine.startup()

        assertEquals(PacketStatus.STORED, dtnPacketDao.getById("pkt-stuck-1")!!.status)
        assertEquals(PacketStatus.STORED, dtnPacketDao.getById("pkt-stuck-2")!!.status)
        assertEquals(PacketStatus.STORED, dtnPacketDao.getById("pkt-normal")!!.status)
        assertTrue("Recovery event must be logged", researchLogDao.logs.any { it.eventType == "FORWARDING_RECOVERY" })
    }

    @Test
    fun testPriorityOrdering() = runBlocking {
        val now = System.currentTimeMillis()
        val normal = createPacketEntity("pkt-normal", "node-a", "node-c", priority = Priority.NORMAL, createdAt = now - 100)
        val medical = createPacketEntity("pkt-med", "node-a", "node-c", priority = Priority.MEDICAL, createdAt = now - 200)
        val sos = createPacketEntity("pkt-sos", "node-a", "node-c", priority = Priority.SOS, createdAt = now - 300)
        val criticalSos = createPacketEntity("pkt-critical-sos", "node-a", "node-c", priority = Priority.CRITICAL_SOS, createdAt = now - 400)

        dtnPacketDao.insert(normal)
        dtnPacketDao.insert(medical)
        dtnPacketDao.insert(sos)
        dtnPacketDao.insert(criticalSos)

        val ordered = dtnPacketDao.getForwardableTo("node-c", now)
        assertEquals(4, ordered.size)
        assertEquals(Priority.CRITICAL_SOS, ordered[0].priority)
        assertEquals(Priority.SOS, ordered[1].priority)
        assertEquals(Priority.MEDICAL, ordered[2].priority)
        assertEquals(Priority.NORMAL, ordered[3].priority)
    }

    @Test
    fun testTtlUnits() = runBlocking {
        val now = System.currentTimeMillis()
        // TTL in seconds: 300 seconds (300,000 ms)
        val packet = createPacketEntity(
            packetId = "pkt-ttl-units",
            source = "node-a",
            dest = "node-c",
            createdAt = now - 10_000L, // created 10 seconds ago
            ttl = 300L, // 300 seconds
            expiresAt = now + 290_000L,
            status = PacketStatus.STORED
        )
        dtnPacketDao.insert(packet)

        val result = engine.forwardSinglePacket(packet, "192.168.49.3", "node-c")
        assertTrue("300-second TTL packet created 10s ago must not be expired", result)
    }

    @Test
    fun testPacketIdUnchanged() = runBlocking {
        val fixedId = UUID.randomUUID().toString()
        val packet = createPacketEntity(
            packetId = fixedId,
            source = "node-a",
            dest = "node-c",
            payload = "Critical telemetry data",
            status = PacketStatus.STORED
        )
        dtnPacketDao.insert(packet)

        engine.forwardSinglePacket(packet, "192.168.49.3", "node-c")

        val sent = transportManager.lastSentPacket
        assertNotNull(sent)
        assertEquals("Packet ID must remain strictly unchanged across hops", fixedId, sent!!.packetId)
        assertEquals("node-a", sent.sourceNodeId)
        assertEquals("node-c", sent.destinationNodeId)
        assertEquals("Critical telemetry data", sent.payload)
    }

    @Test
    fun testRelayCandidateDirectDestination() {
        val direct = RelayCandidate(
            echoNetNodeId = "node-c",
            peerIp = "192.168.49.3",
            isDirectDestination = true
        )
        val indirect = RelayCandidate(
            echoNetNodeId = "node-d",
            peerIp = "192.168.49.4",
            isDirectDestination = false
        )

        assertTrue(direct.isDirectDestination)
        assertFalse(indirect.isDirectDestination)
        assertNull(direct.signalStrength)
        assertNull(direct.batteryPercent)
    }

    @Test
    fun testRelayCandidateScoringAndEligibility() {
        val direct = RelayCandidate(
            echoNetNodeId = "node-c",
            peerIp = "192.168.49.3",
            isDirectDestination = true
        )
        val highRelay = RelayCandidate(
            echoNetNodeId = "node-b",
            peerIp = "192.168.49.2",
            isDirectDestination = false,
            batteryPercent = 90,
            signalStrength = -55,
            role = com.echonet.app.data.model.NodeRole.RELAY
        )
        val criticalBatteryRelay = RelayCandidate(
            echoNetNodeId = "node-d",
            peerIp = "192.168.49.4",
            isDirectDestination = false,
            batteryPercent = 12,
            role = com.echonet.app.data.model.NodeRole.RELAY
        )

        assertTrue(direct.calculateScore() >= RelayCandidate.DIRECT_DESTINATION_SCORE)
        assertTrue(direct.isEligible())

        assertTrue(highRelay.calculateScore() > 0.0)
        assertTrue(highRelay.isEligible())

        assertTrue(criticalBatteryRelay.calculateScore() <= 0.0)
        assertFalse(criticalBatteryRelay.isEligible())
        assertTrue(criticalBatteryRelay.isEligible(isBroadcast = true, isEmergency = true))
    }

    private fun createPacketEntity(
        packetId: String,
        source: String,
        dest: String,
        priority: Priority = Priority.NORMAL,
        createdAt: Long = System.currentTimeMillis(),
        ttl: Long = 86400L,
        expiresAt: Long = createdAt + 86400000L,
        hopCount: Int = 0,
        maxHopCount: Int = 10,
        payload: String = "Test Payload",
        status: PacketStatus = PacketStatus.STORED
    ): DTNPacketEntity {
        return DTNPacketEntity(
            packetId = packetId,
            sourceNodeId = source,
            destinationNodeId = dest,
            messageType = "TEXT",
            priority = priority,
            createdAt = createdAt,
            ttl = ttl,
            expiresAt = expiresAt,
            hopCount = hopCount,
            maxHopCount = maxHopCount,
            ackRequired = false,
            retryCount = 0,
            maxRetries = 10,
            payload = payload,
            nonce = UUID.randomUUID().toString(),
            protocolVersion = 1,
            status = status
        )
    }

    // Fakes
    class FakeDTNPacketDao : DTNPacketDao {
        val packets = mutableMapOf<String, DTNPacketEntity>()

        override fun getAllPackets(): Flow<List<DTNPacketEntity>> = flowOf(packets.values.toList())
        override fun getActivePackets(): Flow<List<DTNPacketEntity>> = flowOf(packets.values.toList())
        override fun getQueuedPackets(): Flow<List<DTNPacketEntity>> = flowOf(packets.values.filter { it.status == PacketStatus.QUEUED })
        override suspend fun getQueuedPacketsList(): List<DTNPacketEntity> = packets.values.filter { it.status == PacketStatus.QUEUED }
        override fun getStoredPackets(): Flow<List<DTNPacketEntity>> = flowOf(packets.values.filter { it.status == PacketStatus.STORED })

        override suspend fun insert(packet: DTNPacketEntity) {
            packets[packet.packetId] = packet
        }

        override suspend fun insertAll(packets: List<DTNPacketEntity>) {
            packets.forEach { insert(it) }
        }

        override suspend fun updateStatus(packetId: String, status: PacketStatus) {
            packets[packetId]?.let {
                packets[packetId] = it.copy(status = status)
            }
        }

        override suspend fun updateStatusByPacketId(packetId: String, status: PacketStatus) {
            updateStatus(packetId, status)
        }

        override suspend fun markAcknowledged(packetId: String): Int {
            val existed = packets[packetId] != null
            if (existed) {
                packets[packetId] = packets[packetId]!!.copy(status = PacketStatus.ACKNOWLEDGED)
                return 1
            }
            return 0
        }

        override suspend fun markRelayed(packetId: String): Int {
            val existed = packets[packetId] != null
            if (existed) {
                packets[packetId] = packets[packetId]!!.copy(status = PacketStatus.RELAYED)
                return 1
            }
            return 0
        }

        override suspend fun markExpired(now: Long): Int {
            var count = 0
            val terminalStatuses = setOf(
                PacketStatus.DELIVERED,
                PacketStatus.ACKNOWLEDGED,
                PacketStatus.EXPIRED,
                PacketStatus.FAILED,
                PacketStatus.CANCELLED
            )
            packets.values.filter { it.expiresAt < now && it.status !in terminalStatuses }.forEach {
                packets[it.packetId] = it.copy(status = PacketStatus.EXPIRED)
                count++
            }
            return count
        }

        override fun getExpiredPackets(): Flow<List<DTNPacketEntity>> =
            flowOf(packets.values.filter { it.status == PacketStatus.EXPIRED }.sortedByDescending { it.createdAt })

        override suspend fun incrementRetry(packetId: String) {}
        override suspend fun deleteDelivered() {
            packets.values.removeAll { it.status == PacketStatus.DELIVERED }
        }

        override suspend fun deleteExpired(now: Long) {
            packets.values.removeAll { it.expiresAt < now }
        }

        override suspend fun deleteAll() {
            packets.clear()
        }

        override fun getQueueSize(): Flow<Int> = flowOf(packets.values.count { it.status == PacketStatus.QUEUED })

        override suspend fun getById(packetId: String): DTNPacketEntity? = packets[packetId]

        override suspend fun existsByNonce(nonce: String): Boolean = packets.values.any { it.nonce == nonce }

        override suspend fun getForwardableTo(destinationNodeId: String, now: Long): List<DTNPacketEntity> {
            return packets.values
                .filter { (it.status == PacketStatus.STORED || it.status == PacketStatus.QUEUED) && it.destinationNodeId == destinationNodeId && it.expiresAt > now }
                .sortedWith(compareBy({ it.priority.ordinal }, { it.createdAt }))
        }

        override suspend fun getForwardableToOrBroadcast(destinationNodeId: String, now: Long): List<DTNPacketEntity> {
            return packets.values
                .filter {
                    it.expiresAt > now && (
                        ((it.status == PacketStatus.STORED || it.status == PacketStatus.QUEUED) && (it.destinationNodeId == destinationNodeId || it.destinationNodeId == "BROADCAST"))
                        || (it.status == PacketStatus.FORWARDING && it.destinationNodeId == "BROADCAST")
                    )
                }
                .sortedWith(compareBy({ it.priority.ordinal }, { it.createdAt }))
        }

        override suspend fun updateHopCount(packetId: String, hopCount: Int) {
            packets[packetId]?.let {
                packets[packetId] = it.copy(hopCount = hopCount)
            }
        }

        override suspend fun recoverStuckForwarding(): Int {
            var count = 0
            packets.values.filter { it.status == PacketStatus.FORWARDING }.forEach {
                packets[it.packetId] = it.copy(status = PacketStatus.STORED)
                count++
            }
            return count
        }
    }

    class FakeForwardingEventDao : ForwardingEventDao {
        val events = mutableListOf<ForwardingEventEntity>()
        override suspend fun insert(event: ForwardingEventEntity) { events.add(event) }
        override suspend fun insertAll(events: List<ForwardingEventEntity>) { this.events.addAll(events) }
        override fun getEventsForPacket(packetId: String): Flow<List<ForwardingEventEntity>> = flowOf(events.filter { it.packetId == packetId })
        override fun getAllEvents(): Flow<List<ForwardingEventEntity>> = flowOf(events)
        override suspend fun deleteAll() { events.clear() }
    }

    class FakeResearchLogDao : ResearchLogDao {
        val logs = mutableListOf<ResearchLogEntity>()
        override suspend fun insert(log: ResearchLogEntity) { logs.add(log) }
        override suspend fun insertAll(logs: List<ResearchLogEntity>) { this.logs.addAll(logs) }
        override fun getAllLogs(): Flow<List<ResearchLogEntity>> = flowOf(logs)
        override fun getLogsByType(eventType: String): Flow<List<ResearchLogEntity>> = flowOf(logs.filter { it.eventType == eventType })
        override suspend fun deleteAll() { logs.clear() }
    }

    class FakeIdentityManager(private val deviceId: String) : IdentityManager() {
        override suspend fun getDeviceId(): String = deviceId
    }

    class FakeTransportManager(
        dtnDao: DTNPacketDao,
        researchDao: ResearchLogDao,
        idManager: IdentityManager
    ) : WifiDirectTransportManager(dtnDao, researchDao, idManager, javax.inject.Provider { throw IllegalStateException() }) {
        var sendSuccess = true
        var lastSentPacket: DTNPacket? = null
        val sentPackets = mutableListOf<Pair<String, DTNPacket>>()

        override suspend fun sendPacketToPeer(peerIp: String, packet: DTNPacket): Boolean {
            return if (sendSuccess) {
                lastSentPacket = packet
                sentPackets.add(peerIp to packet)
                true
            } else {
                false
            }
        }
    }
}
