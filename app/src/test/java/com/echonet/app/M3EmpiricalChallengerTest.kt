package com.echonet.app

import com.echonet.app.data.local.db.Converters
import com.echonet.app.data.local.db.dao.*
import com.echonet.app.data.local.db.entity.*
import com.echonet.app.data.model.DeviceIdentity
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.local.mesh.*
import com.echonet.app.data.model.*
import com.echonet.app.data.repository.MessagesRepository
import com.google.gson.Gson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.UUID

/**
 * M3 Empirical Challenger Adversarial Test Suite.
 *
 * Rigorously challenges and stress-tests:
 * 1. 12-state DTN packet lifecycle transitions and corrupted string fallback.
 * 2. Strict 6-level Priority queue preemption under extreme queue congestion (1,000+ packets).
 * 3. Store-carry-forward persistence across simulated process death/restarts and recoverStuckForwarding().
 * 4. Non-destructive markExpired() preservation of delivered/acknowledged packets and audit records.
 * 5. Inbound deduplication & multi-hop intermediate relay correctness per DEC-020 (RELAYED != DELIVERED).
 * 6. Authenticated SOS cancellation auditability without data deletion.
 */
class M3EmpiricalChallengerTest {

    private lateinit var converters: Converters
    private lateinit var dtnPacketDao: FakeDTNPacketDao
    private lateinit var messageDao: FakeMessageDao
    private lateinit var threadDao: FakeThreadDao
    private lateinit var researchLogDao: FakeResearchLogDao
    private lateinit var forwardingEventDao: FakeForwardingEventDao
    private lateinit var identityManager: FakeIdentityManager
    private lateinit var transportManager: FakeTransportManager
    private lateinit var engine: PacketForwardingEngine
    private lateinit var messagesRepository: MessagesRepository

    private val nodeA = "node-alpha-originator"
    private val nodeB = "node-beta-relay"
    private val nodeC = "node-gamma-destination"

    @Before
    fun setUp() {
        converters = Converters()
        dtnPacketDao = FakeDTNPacketDao()
        messageDao = FakeMessageDao()
        threadDao = FakeThreadDao()
        researchLogDao = FakeResearchLogDao()
        forwardingEventDao = FakeForwardingEventDao()
        identityManager = FakeIdentityManager(nodeA, "AlphaNode")
        transportManager = FakeTransportManager(dtnPacketDao, researchLogDao, identityManager)

        engine = PacketForwardingEngine(
            dtnPacketDao = dtnPacketDao,
            forwardingEventDao = forwardingEventDao,
            researchLogDao = researchLogDao,
            identityManager = identityManager,
            transportManager = transportManager,
            messageDao = messageDao,
            threadDao = threadDao
        )
        transportManager.customEngine = engine

        messagesRepository = MessagesRepository(
            messageDao = messageDao,
            threadDao = threadDao,
            identityManager = identityManager,
            dtnPacketDao = dtnPacketDao,
            packetForwardingEngine = engine
        )
    }

    // -------------------------------------------------------------------------
    // Challenge 1: 12-State DTN Packet Lifecycle & Converters Resilience
    // -------------------------------------------------------------------------

    @Test
    fun testTwelvePacketLifecycleStatesCompleteAndDistinct() {
        val allStatuses = PacketStatus.entries
        assertEquals("DTN packet lifecycle must define exactly 12 distinct states", 12, allStatuses.size)

        val requiredStates = setOf(
            PacketStatus.CREATION,
            PacketStatus.QUEUED,
            PacketStatus.STORED,
            PacketStatus.FORWARDING,
            PacketStatus.RELAYED,
            PacketStatus.DELIVERED,
            PacketStatus.ACKNOWLEDGED,
            PacketStatus.EXPIRED,
            PacketStatus.CANCELLED,
            PacketStatus.FAILED,
            PacketStatus.UNKNOWN,
            PacketStatus.RETRYING
        )
        assertEquals(requiredStates, allStatuses.toSet())

        // Roundtrip each state through Room Converter
        allStatuses.forEach { status ->
            val serialized = converters.fromPacketStatus(status)
            val deserialized = converters.toPacketStatus(serialized)
            assertEquals("Roundtrip serialization failed for $status", status, deserialized)
        }

        // Adversarial string injection: unknown/corrupted state string MUST safely fall back to QUEUED
        val fallback = converters.toPacketStatus("CORRUPTED_INJECTED_STATUS_VALUE")
        assertEquals(PacketStatus.QUEUED, fallback)
    }

    @Test
    fun testSevenMessageStatusesCompleteAndDistinct() {
        val allMessageStatuses = MessageStatus.entries
        assertEquals(7, allMessageStatuses.size)

        val required = setOf(
            MessageStatus.SENT,
            MessageStatus.QUEUED,
            MessageStatus.RELAYED,
            MessageStatus.DELIVERED,
            MessageStatus.EXPIRED,
            MessageStatus.CANCELLED,
            MessageStatus.FAILED
        )
        assertEquals(required, allMessageStatuses.toSet())

        allMessageStatuses.forEach { status ->
            val str = converters.fromMessageStatus(status)
            val decoded = converters.toMessageStatus(str)
            assertEquals(status, decoded)
        }

        val fallback = converters.toMessageStatus("MALFORMED_STATUS_STRING")
        assertEquals(MessageStatus.QUEUED, fallback)
    }

    // -------------------------------------------------------------------------
    // Challenge 2: 6-Level Priority Queue Preemption Under Massive Congestion
    // -------------------------------------------------------------------------

    @Test
    fun testPriorityQueuePreemptionUnderMassiveCongestion() = runBlocking {
        val now = System.currentTimeMillis()
        val totalPackets = 1200
        val createdEntities = mutableListOf<DTNPacketEntity>()

        // Seed 1000 lower priority packets first (NORMAL, INFORMATION, HELP, MEDICAL)
        for (i in 0 until 1000) {
            val prio = when (i % 4) {
                0 -> Priority.NORMAL
                1 -> Priority.INFORMATION
                2 -> Priority.HELP
                else -> Priority.MEDICAL
            }
            val pkt = createPacketEntity(
                id = "bulk-$i",
                prio = prio,
                createdAt = now + i,
                dest = nodeC
            )
            createdEntities.add(pkt)
        }

        // Now inject 100 SOS and 100 CRITICAL_SOS alerts LATER in time
        for (i in 0 until 100) {
            createdEntities.add(
                createPacketEntity(
                    id = "sos-$i",
                    prio = Priority.SOS,
                    createdAt = now + 2000 + i,
                    dest = nodeC
                )
            )
            createdEntities.add(
                createPacketEntity(
                    id = "crit-$i",
                    prio = Priority.CRITICAL_SOS,
                    createdAt = now + 3000 + i,
                    dest = nodeC
                )
            )
        }

        // Shuffle and insert into DAO
        createdEntities.shuffled().forEach { dtnPacketDao.insert(it) }

        // Fetch forwardable queue
        val forwardable = dtnPacketDao.getForwardableTo(nodeC, now)
        assertEquals(totalPackets, forwardable.size)

        // Verify: The first 100 packets MUST all be CRITICAL_SOS (priority 0)
        for (i in 0 until 100) {
            assertEquals("Index $i must be CRITICAL_SOS", Priority.CRITICAL_SOS, forwardable[i].priority)
        }

        // The next 100 packets MUST all be SOS (priority 1)
        for (i in 100 until 200) {
            assertEquals("Index $i must be SOS", Priority.SOS, forwardable[i].priority)
        }

        // The next packets must be MEDICAL (priority 2), then HELP (3), INFORMATION (4), NORMAL (5)
        for (i in 0 until forwardable.size - 1) {
            assertTrue(
                "Priority ordering inversion at index $i: ${forwardable[i].priority} vs ${forwardable[i + 1].priority}",
                forwardable[i].priority.value <= forwardable[i + 1].priority.value
            )
            if (forwardable[i].priority == forwardable[i + 1].priority) {
                assertTrue(
                    "FIFO ordering within priority violated at index $i",
                    forwardable[i].createdAt <= forwardable[i + 1].createdAt
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // Challenge 3: Process Death & Startup Recovery (recoverStuckForwarding)
    // -------------------------------------------------------------------------

    @Test
    fun testProcessDeathRecoveryPreservesRelayedAndDeliveredPackets() = runBlocking {
        val now = System.currentTimeMillis()

        // 1. Packets that were mid-transmission (FORWARDING) when process died
        dtnPacketDao.insert(createPacketEntity("stuck-crit", Priority.CRITICAL_SOS, now, status = PacketStatus.FORWARDING))
        dtnPacketDao.insert(createPacketEntity("stuck-norm", Priority.NORMAL, now, status = PacketStatus.FORWARDING))

        // 2. Packet already successfully relayed to intermediate hop
        dtnPacketDao.insert(createPacketEntity("relayed-hop1", Priority.SOS, now, status = PacketStatus.RELAYED))

        // 3. Packets in terminal states
        dtnPacketDao.insert(createPacketEntity("del-ok", Priority.NORMAL, now, status = PacketStatus.DELIVERED))
        dtnPacketDao.insert(createPacketEntity("ack-ok", Priority.CRITICAL_SOS, now, status = PacketStatus.ACKNOWLEDGED))
        dtnPacketDao.insert(createPacketEntity("cancel-ok", Priority.SOS, now, status = PacketStatus.CANCELLED))
        dtnPacketDao.insert(createPacketEntity("fail-ok", Priority.NORMAL, now, status = PacketStatus.FAILED))

        // 4. Packets still in initial queue
        dtnPacketDao.insert(createPacketEntity("queued-pkt", Priority.HELP, now, status = PacketStatus.QUEUED))

        // Simulate app crash and reboot: new engine instance calling startup()
        val rebootEngine = PacketForwardingEngine(
            dtnPacketDao = dtnPacketDao,
            forwardingEventDao = forwardingEventDao,
            researchLogDao = researchLogDao,
            identityManager = identityManager,
            transportManager = transportManager
        )
        rebootEngine.startup()

        // Assertions:
        // Stuck FORWARDING packets MUST be reset to STORED
        assertEquals(PacketStatus.STORED, dtnPacketDao.getById("stuck-crit")!!.status)
        assertEquals(PacketStatus.STORED, dtnPacketDao.getById("stuck-norm")!!.status)

        // RELAYED packets MUST NOT be reverted or re-transmitted
        assertEquals(PacketStatus.RELAYED, dtnPacketDao.getById("relayed-hop1")!!.status)

        // Terminal states MUST remain intact
        assertEquals(PacketStatus.DELIVERED, dtnPacketDao.getById("del-ok")!!.status)
        assertEquals(PacketStatus.ACKNOWLEDGED, dtnPacketDao.getById("ack-ok")!!.status)
        assertEquals(PacketStatus.CANCELLED, dtnPacketDao.getById("cancel-ok")!!.status)
        assertEquals(PacketStatus.FAILED, dtnPacketDao.getById("fail-ok")!!.status)

        // QUEUED packet remains QUEUED
        assertEquals(PacketStatus.QUEUED, dtnPacketDao.getById("queued-pkt")!!.status)

        // Verify recovery log was recorded
        assertTrue(researchLogDao.logs.any { it.eventType == "FORWARDING_RECOVERY" })
    }

    // -------------------------------------------------------------------------
    // Challenge 4: Non-Destructive Batch Expiration Handling (markExpired)
    // -------------------------------------------------------------------------

    @Test
    fun testMarkExpiredIsNonDestructiveAndProtectsDeliveredAndAcknowledged() = runBlocking {
        val now = System.currentTimeMillis()

        // Active packets whose expiresAt has passed
        dtnPacketDao.insert(createPacketEntity("exp-queued", Priority.NORMAL, now - 10000, status = PacketStatus.QUEUED, expiresAt = now - 500))
        dtnPacketDao.insert(createPacketEntity("exp-stored", Priority.HELP, now - 10000, status = PacketStatus.STORED, expiresAt = now - 200))

        // Active packets that are still valid
        dtnPacketDao.insert(createPacketEntity("valid-queued", Priority.NORMAL, now, status = PacketStatus.QUEUED, expiresAt = now + 50000))

        // Terminal packets whose timestamp is in the past - MUST NOT transition to EXPIRED
        dtnPacketDao.insert(createPacketEntity("past-delivered", Priority.NORMAL, now - 20000, status = PacketStatus.DELIVERED, expiresAt = now - 1000))
        dtnPacketDao.insert(createPacketEntity("past-acknowledged", Priority.CRITICAL_SOS, now - 20000, status = PacketStatus.ACKNOWLEDGED, expiresAt = now - 1000))
        dtnPacketDao.insert(createPacketEntity("past-cancelled", Priority.SOS, now - 20000, status = PacketStatus.CANCELLED, expiresAt = now - 1000))
        dtnPacketDao.insert(createPacketEntity("past-failed", Priority.NORMAL, now - 20000, status = PacketStatus.FAILED, expiresAt = now - 1000))

        val initialCount = dtnPacketDao.packets.size

        // Execute batch expiration
        val expiredCount = dtnPacketDao.markExpired(now)
        assertEquals("Exactly 2 active expired packets should transition to EXPIRED", 2, expiredCount)

        // Non-destructive check: row count in SQLite must be identical!
        assertEquals("Zero rows must be deleted by markExpired", initialCount, dtnPacketDao.packets.size)

        // Active expired packets transitioned to EXPIRED
        assertEquals(PacketStatus.EXPIRED, dtnPacketDao.getById("exp-queued")!!.status)
        assertEquals(PacketStatus.EXPIRED, dtnPacketDao.getById("exp-stored")!!.status)

        // Valid packet is unchanged
        assertEquals(PacketStatus.QUEUED, dtnPacketDao.getById("valid-queued")!!.status)

        // Past terminal packets MUST NOT be changed to EXPIRED
        assertEquals(PacketStatus.DELIVERED, dtnPacketDao.getById("past-delivered")!!.status)
        assertEquals(PacketStatus.ACKNOWLEDGED, dtnPacketDao.getById("past-acknowledged")!!.status)
        assertEquals(PacketStatus.CANCELLED, dtnPacketDao.getById("past-cancelled")!!.status)
        assertEquals(PacketStatus.FAILED, dtnPacketDao.getById("past-failed")!!.status)
    }

    // -------------------------------------------------------------------------
    // Challenge 5: Inbound Deduplication & Intermediate Relay (DEC-020 Compliance)
    // -------------------------------------------------------------------------

    @Test
    fun testIntermediateRelayNeverClaimsDeliveredAndSuppressesDuplicates() = runBlocking {
        // Multi-hop topology: Node A (Originator) -> Node B (Relay) -> Node C (Destination)
        // Setup Node B (Relay) engine
        val relayIdentity = FakeIdentityManager(nodeB, "RelayBeta")
        val relayTransport = FakeTransportManager(FakeDTNPacketDao(), FakeResearchLogDao(), relayIdentity)
        val relayDtnDao = FakeDTNPacketDao()
        val relayMessageDao = FakeMessageDao()
        val relayEngine = PacketForwardingEngine(
            dtnPacketDao = relayDtnDao,
            forwardingEventDao = FakeForwardingEventDao(),
            researchLogDao = FakeResearchLogDao(),
            identityManager = relayIdentity,
            transportManager = relayTransport,
            messageDao = relayMessageDao
        )

        // Node A constructs packet destined for Node C
        val packetId = "dtn-multihop-test-101"
        val packetNonce = "nonce-unique-abc-123"
        val packet = DTNPacket(
            packetId = packetId,
            sourceNodeId = nodeA,
            destinationNodeId = nodeC, // NOT Node B!
            messageType = "CHAT",
            priority = Priority.NORMAL,
            payload = "Adversarial relay payload",
            nonce = packetNonce,
            ttl = 3600L,
            hopCount = 0,
            maxHopCount = 10,
            ackRequired = true,
            status = PacketStatus.QUEUED
        )

        // Node A forwards to Node B (Relay)
        engine.registerPeerNodeId("192.168.49.20", nodeB)
        transportManager.connected = true
        transportManager.sendSuccess = true

        val nodeAEntity = packet.toEntity(status = PacketStatus.QUEUED)
        dtnPacketDao.insert(nodeAEntity)

        val sentToRelay = engine.forwardSinglePacket(nodeAEntity, "192.168.49.20", nodeB)
        assertTrue(sentToRelay)

        // DEC-020 Invariant 1: Node A status MUST become RELAYED, NOT DELIVERED!
        val nodeAStatus = dtnPacketDao.getById(packetId)!!.status
        assertEquals("Originator must mark intermediate handoff as RELAYED", PacketStatus.RELAYED, nodeAStatus)
        assertNotEquals("Originator MUST NOT claim DELIVERED upon intermediate handoff (DEC-020)", PacketStatus.DELIVERED, nodeAStatus)

        // Node B receives packet over wire
        relayEngine.onPacketReceived(packet, "192.168.49.10")

        // DEC-020 Invariant 2: Node B (Relay) must store packet as STORED, NEVER DELIVERED!
        val relayEntity = relayDtnDao.getById(packetId)
        assertNotNull("Relay must store forwardable packet", relayEntity)
        assertEquals("Relay must store packet as STORED for forwarding", PacketStatus.STORED, relayEntity!!.status)
        assertNotEquals("Relay node MUST NEVER mark packet as DELIVERED", PacketStatus.DELIVERED, relayEntity.status)

        // Duplicate suppression stress: Node A transmits the same packet to Node B a second time
        relayEngine.onPacketReceived(packet, "192.168.49.10")

        // Verify duplicate was suppressed without corrupting status
        assertEquals(PacketStatus.STORED, relayDtnDao.getById(packetId)!!.status)
        assertEquals("Duplicate must not create duplicate entities", 1, relayDtnDao.packets.size)

        // Setup Node C (Final Destination)
        val destIdentity = FakeIdentityManager(nodeC, "DestGamma")
        val destTransport = FakeTransportManager(FakeDTNPacketDao(), FakeResearchLogDao(), destIdentity)
        val destDtnDao = FakeDTNPacketDao()
        val destMessageDao = FakeMessageDao()
        val destThreadDao = FakeThreadDao()
        val destEngine = PacketForwardingEngine(
            dtnPacketDao = destDtnDao,
            forwardingEventDao = FakeForwardingEventDao(),
            researchLogDao = FakeResearchLogDao(),
            identityManager = destIdentity,
            transportManager = destTransport,
            messageDao = destMessageDao,
            threadDao = destThreadDao
        )

        // Node B forwards to Node C
        destEngine.registerPeerNodeId("192.168.49.20", nodeB)
        destTransport.sendSuccess = true
        val packetAtHop1 = packet.copy(hopCount = 1)
        destEngine.onPacketReceived(packetAtHop1, "192.168.49.20")

        // DEC-020 Invariant 3: Node C (Final Destination) marks packet DELIVERED!
        val destEntity = destDtnDao.getById(packetId)
        assertNotNull(destEntity)
        assertEquals("Final destination MUST mark packet as DELIVERED", PacketStatus.DELIVERED, destEntity!!.status)

        // Verify Node C sends ACK back to Node A
        val returnAck = destTransport.lastSentPacket
        assertNotNull("Destination must generate return ACK packet", returnAck)
        assertEquals("ACK", returnAck!!.messageType)
        assertEquals(nodeA, returnAck.destinationNodeId)

        // Node A receives return ACK
        engine.onPacketReceived(returnAck)

        // DEC-020 Invariant 4: Only signed destination ACK transitions Node A to ACKNOWLEDGED!
        val finalOriginatorStatus = dtnPacketDao.getById(packetId)!!.status
        assertEquals("Originator marks packet ACKNOWLEDGED upon destination ACK arrival", PacketStatus.ACKNOWLEDGED, finalOriginatorStatus)
    }

    // -------------------------------------------------------------------------
    // Challenge 6: Authenticated SOS Cancellation Preserves Auditability
    // -------------------------------------------------------------------------

    @Test
    fun testSosCancellationPreservesAuditRecordsNonDestructively() = runBlocking {
        val sosPacketId = "sos-emergency-999"
        val sosCancelId = "cancel-sos-999"

        // Seed active SOS alert in Room
        dtnPacketDao.insert(
            createPacketEntity(
                id = sosPacketId,
                prio = Priority.CRITICAL_SOS,
                createdAt = System.currentTimeMillis(),
                dest = "BROADCAST",
                status = PacketStatus.QUEUED
            )
        )
        messageDao.insert(
            MessageEntity(
                id = sosPacketId,
                threadId = "emergency_sos",
                fromId = nodeA,
                fromName = "SOS Alert",
                content = "EMERGENCY SOS: Trapped",
                type = MessageType.SOS,
                status = MessageStatus.QUEUED
            )
        )

        // Broadcast authenticated cancellation
        val cancelPayload = SosCancelPayload(
            targetSosPacketId = sosPacketId,
            originatorDeviceId = nodeA,
            cancelledAt = System.currentTimeMillis(),
            reason = "False alarm - rescued"
        )
        val cancelPacket = DTNPacket(
            packetId = cancelCancelPacketId(),
            sourceNodeId = nodeA,
            destinationNodeId = "BROADCAST",
            messageType = PacketForwardingEngine.MESSAGE_TYPE_SOS_CANCEL,
            priority = Priority.CRITICAL_SOS,
            payload = Gson().toJson(cancelPayload),
            status = PacketStatus.QUEUED
        )

        // Process cancellation
        engine.onPacketReceived(cancelPacket)

        // Verify SOS record in SQLite is CANCELLED (NOT deleted!)
        val sosEntity = dtnPacketDao.getById(sosPacketId)
        assertNotNull("Cancelled SOS record MUST be retained in SQLite for audit history", sosEntity)
        assertEquals(PacketStatus.CANCELLED, sosEntity!!.status)

        val sosMsg = messageDao.getById(sosPacketId)
        assertNotNull("Cancelled SOS message MUST be retained in SQLite for audit history", sosMsg)
        assertEquals(MessageStatus.CANCELLED, sosMsg!!.status)
    }

    private fun cancelCancelPacketId(): String = "cancel-packet-${UUID.randomUUID()}"

    private fun createPacketEntity(
        id: String,
        prio: Priority,
        createdAt: Long,
        dest: String = nodeC,
        status: PacketStatus = PacketStatus.QUEUED,
        expiresAt: Long = createdAt + 86400000L
    ): DTNPacketEntity {
        return DTNPacketEntity(
            packetId = id,
            sourceNodeId = nodeA,
            destinationNodeId = dest,
            messageType = "TEXT",
            priority = prio,
            createdAt = createdAt,
            ttl = 86400L,
            expiresAt = expiresAt,
            hopCount = 0,
            maxHopCount = 10,
            ackRequired = true,
            retryCount = 0,
            maxRetries = 10,
            payload = "Payload $id",
            nonce = UUID.randomUUID().toString(),
            protocolVersion = 1,
            status = status
        )
    }

    // -------------------------------------------------------------------------
    // Test Fakes Matching Real Dao and Manager Contracts
    // -------------------------------------------------------------------------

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
            packets[packetId]?.let { packets[packetId] = it.copy(status = status) }
        }

        override suspend fun updateStatusByPacketId(packetId: String, status: PacketStatus) {
            updateStatus(packetId, status)
        }

        override suspend fun markAcknowledged(packetId: String): Int {
            return if (packets.containsKey(packetId)) {
                packets[packetId] = packets[packetId]!!.copy(status = PacketStatus.ACKNOWLEDGED)
                1
            } else 0
        }

        override suspend fun markRelayed(packetId: String): Int {
            return if (packets.containsKey(packetId)) {
                packets[packetId] = packets[packetId]!!.copy(status = PacketStatus.RELAYED)
                1
            } else 0
        }

        override suspend fun markExpired(now: Long): Int {
            var count = 0
            val terminal = setOf(
                PacketStatus.DELIVERED,
                PacketStatus.ACKNOWLEDGED,
                PacketStatus.EXPIRED,
                PacketStatus.FAILED,
                PacketStatus.CANCELLED
            )
            packets.values.filter { it.expiresAt < now && it.status !in terminal }.forEach {
                packets[it.packetId] = it.copy(status = PacketStatus.EXPIRED)
                count++
            }
            return count
        }

        override fun getExpiredPackets(): Flow<List<DTNPacketEntity>> =
            flowOf(packets.values.filter { it.status == PacketStatus.EXPIRED })

        override suspend fun incrementRetry(packetId: String) {}
        override suspend fun deleteDelivered() { packets.values.removeAll { it.status == PacketStatus.DELIVERED } }
        override suspend fun deleteExpired(now: Long) { packets.values.removeAll { it.expiresAt < now } }
        override suspend fun deleteAll() { packets.clear() }
        override fun getQueueSize(): Flow<Int> = flowOf(packets.values.count { it.status == PacketStatus.QUEUED })
        override suspend fun getById(packetId: String): DTNPacketEntity? = packets[packetId]
        override suspend fun existsByNonce(nonce: String): Boolean = packets.values.any { it.nonce == nonce }

        override suspend fun getForwardableTo(destinationNodeId: String, now: Long): List<DTNPacketEntity> {
            return packets.values
                .filter { (it.status == PacketStatus.STORED || it.status == PacketStatus.QUEUED) && it.destinationNodeId == destinationNodeId && it.expiresAt > now }
                .sortedWith(compareBy({ it.priority.value }, { it.createdAt }))
        }

        override suspend fun getForwardableToOrBroadcast(destinationNodeId: String, now: Long): List<DTNPacketEntity> {
            return packets.values
                .filter {
                    it.expiresAt > now && (
                        ((it.status == PacketStatus.STORED || it.status == PacketStatus.QUEUED) && (it.destinationNodeId == destinationNodeId || it.destinationNodeId == "BROADCAST"))
                        || (it.status == PacketStatus.FORWARDING && it.destinationNodeId == "BROADCAST")
                    )
                }
                .sortedWith(compareBy({ it.priority.value }, { it.createdAt }))
        }

        override suspend fun updateHopCount(packetId: String, hopCount: Int) {
            packets[packetId]?.let { packets[packetId] = it.copy(hopCount = hopCount) }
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

    class FakeMessageDao : MessageDao {
        val messages = mutableMapOf<String, MessageEntity>()

        override fun getMessagesByThread(threadId: String): Flow<List<MessageEntity>> =
            flowOf(messages.values.filter { it.threadId == threadId }.sortedByDescending { it.timestamp })

        override fun getRecentMessages(limit: Int): Flow<List<MessageEntity>> =
            flowOf(messages.values.sortedByDescending { it.timestamp }.take(limit))

        override suspend fun insert(message: MessageEntity) {
            messages[message.id] = message
        }

        override suspend fun insertAll(messages: List<MessageEntity>) {
            messages.forEach { insert(it) }
        }

        override suspend fun updateStatus(messageId: String, status: MessageStatus) {
            messages[messageId]?.let { messages[messageId] = it.copy(status = status) }
        }

        override fun getUnreadCount(threadId: String, localNodeId: String): Flow<Int> =
            flowOf(messages.values.count { it.threadId == threadId && it.status != MessageStatus.DELIVERED && it.fromId != localNodeId })

        override fun getUnreadCount(threadId: String): Flow<Int> =
            flowOf(messages.values.count { it.threadId == threadId && it.status != MessageStatus.DELIVERED && it.fromName != "You" })

        override suspend fun markExpired(messageId: String) {
            messages[messageId]?.let {
                if (it.status != MessageStatus.DELIVERED) {
                    messages[messageId] = it.copy(status = MessageStatus.EXPIRED)
                }
            }
        }

        override suspend fun getByStatus(status: MessageStatus): List<MessageEntity> =
            messages.values.filter { it.status == status }

        override suspend fun deleteByThread(threadId: String) {
            messages.values.removeAll { it.threadId == threadId }
        }

        override suspend fun deleteAll() {
            messages.clear()
        }

        override suspend fun getById(messageId: String): MessageEntity? = messages[messageId]
    }

    class FakeThreadDao : ThreadDao {
        val threads = mutableMapOf<String, ThreadEntity>()
        override fun getAllThreads(): Flow<List<ThreadEntity>> = flowOf(threads.values.sortedByDescending { it.createdAt })
        override suspend fun insert(thread: ThreadEntity) { threads[thread.id] = thread }
        override suspend fun insertAll(threads: List<ThreadEntity>) { threads.forEach { insert(it) } }
        override suspend fun updateUnreadCount(threadId: String, count: Int) { threads[threadId]?.let { threads[threadId] = it.copy(unread = count) } }
        override suspend fun incrementUnread(threadId: String) { threads[threadId]?.let { threads[threadId] = it.copy(unread = it.unread + 1) } }
        override suspend fun getById(threadId: String): ThreadEntity? = threads[threadId]
        override suspend fun delete(thread: ThreadEntity) { threads.remove(thread.id) }
        override suspend fun deleteAll() { threads.clear() }
    }

    class FakeResearchLogDao : ResearchLogDao {
        val logs = mutableListOf<ResearchLogEntity>()
        override suspend fun insert(log: ResearchLogEntity) { logs.add(log) }
        override suspend fun insertAll(logs: List<ResearchLogEntity>) { this.logs.addAll(logs) }
        override fun getAllLogs(): Flow<List<ResearchLogEntity>> = flowOf(logs)
        override fun getLogsByType(eventType: String): Flow<List<ResearchLogEntity>> = flowOf(logs.filter { it.eventType == eventType })
        override suspend fun deleteAll() { logs.clear() }
    }

    class FakeForwardingEventDao : ForwardingEventDao {
        val events = mutableListOf<ForwardingEventEntity>()
        override suspend fun insert(event: ForwardingEventEntity) { events.add(event) }
        override suspend fun insertAll(events: List<ForwardingEventEntity>) { this.events.addAll(events) }
        override fun getEventsForPacket(packetId: String): Flow<List<ForwardingEventEntity>> = flowOf(events.filter { it.packetId == packetId })
        override fun getAllEvents(): Flow<List<ForwardingEventEntity>> = flowOf(events)
        override suspend fun deleteAll() { events.clear() }
    }

    class FakeIdentityManager(private val deviceId: String, private val nodeName: String = "TestNode") : IdentityManager(
        android.content.ContextWrapper(null)
    ) {
        override suspend fun getDeviceId(): String = deviceId
        override suspend fun getNodeName(): String = nodeName
        override fun deriveSharedSecret(peerPublicKey: ByteArray): ByteArray? = ByteArray(32) { 0x42 }
    }

    class FakeTransportManager(
        dtnDao: DTNPacketDao,
        researchDao: ResearchLogDao,
        identityMgr: IdentityManager
    ) : WifiDirectTransportManager(
        dtnPacketDao = dtnDao,
        researchLogDao = researchDao,
        identityManager = identityMgr,
        forwardingEngineProvider = { error("Fake") }
    ) {
        var connected = true
        var sendSuccess = true
        var lastSentPacket: DTNPacket? = null

        override suspend fun sendPacketToPeer(peerIp: String, packet: DTNPacket): Boolean {
            if (!connected) return false
            lastSentPacket = packet
            return sendSuccess
        }
    }
}
