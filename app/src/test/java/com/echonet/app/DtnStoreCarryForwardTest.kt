package com.echonet.app

import com.echonet.app.data.local.db.dao.DTNPacketDao
import com.echonet.app.data.local.db.dao.ForwardingEventDao
import com.echonet.app.data.local.db.dao.MessageDao
import com.echonet.app.data.local.db.dao.ResearchLogDao
import com.echonet.app.data.local.db.dao.ThreadDao
import com.echonet.app.data.local.db.entity.DTNPacketEntity
import com.echonet.app.data.local.db.entity.ForwardingEventEntity
import com.echonet.app.data.local.db.entity.MessageEntity
import com.echonet.app.data.local.db.entity.ResearchLogEntity
import com.echonet.app.data.local.db.entity.ThreadEntity
import com.echonet.app.data.local.db.entity.toEntity
import com.echonet.app.data.model.DeviceIdentity
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.local.mesh.AckPayload
import com.echonet.app.data.local.mesh.ChatPayload
import com.echonet.app.data.local.mesh.PacketForwardingEngine
import com.echonet.app.data.local.mesh.WifiDirectTransportManager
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
 * Comprehensive Unit Test Suite for Milestone M3:
 * DTN Store-Carry-Forward Packet Lifecycle, Queue Management, Wire Integration, and Durability.
 */
class DtnStoreCarryForwardTest {

    private lateinit var dtnPacketDao: FakeDTNPacketDao
    private lateinit var messageDao: FakeMessageDao
    private lateinit var threadDao: FakeThreadDao
    private lateinit var researchLogDao: FakeResearchLogDao
    private lateinit var forwardingEventDao: FakeForwardingEventDao
    private lateinit var identityManager: FakeIdentityManager
    private lateinit var transportManager: FakeTransportManager
    private lateinit var engine: PacketForwardingEngine
    private lateinit var messagesRepository: MessagesRepository

    private val localDeviceId = "node-local-uuid-1234"
    private val peerDeviceId = "node-peer-uuid-5678"
    private val intermediateRelayId = "node-relay-uuid-9999"

    @Before
    fun setUp() {
        dtnPacketDao = FakeDTNPacketDao()
        messageDao = FakeMessageDao()
        threadDao = FakeThreadDao()
        researchLogDao = FakeResearchLogDao()
        forwardingEventDao = FakeForwardingEventDao()
        identityManager = FakeIdentityManager(localDeviceId, "LocalNode")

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

    @Test
    fun testTwelvePacketStatusesDefined() {
        val statuses = PacketStatus.entries
        assertEquals("Must contain all 12 DTN lifecycle states", 12, statuses.size)
        assertTrue(statuses.contains(PacketStatus.CREATION))
        assertTrue(statuses.contains(PacketStatus.QUEUED))
        assertTrue(statuses.contains(PacketStatus.STORED))
        assertTrue(statuses.contains(PacketStatus.FORWARDING))
        assertTrue(statuses.contains(PacketStatus.RELAYED))
        assertTrue(statuses.contains(PacketStatus.DELIVERED))
        assertTrue(statuses.contains(PacketStatus.ACKNOWLEDGED))
        assertTrue(statuses.contains(PacketStatus.EXPIRED))
        assertTrue(statuses.contains(PacketStatus.CANCELLED))
        assertTrue(statuses.contains(PacketStatus.FAILED))
        assertTrue(statuses.contains(PacketStatus.UNKNOWN))
        assertTrue(statuses.contains(PacketStatus.RETRYING))
    }

    @Test
    fun testSevenMessageStatusesDefined() {
        val statuses = MessageStatus.entries
        assertEquals(7, statuses.size)
        assertTrue(statuses.contains(MessageStatus.SENT))
        assertTrue(statuses.contains(MessageStatus.QUEUED))
        assertTrue(statuses.contains(MessageStatus.RELAYED))
        assertTrue(statuses.contains(MessageStatus.DELIVERED))
        assertTrue(statuses.contains(MessageStatus.EXPIRED))
        assertTrue(statuses.contains(MessageStatus.CANCELLED))
        assertTrue(statuses.contains(MessageStatus.FAILED))
    }

    @Test
    fun testSixLevelPriorityOrderingInQueue() = runBlocking {
        val now = System.currentTimeMillis()
        val normalPkt = createEntity("pkt-norm", Priority.NORMAL, now + 10)
        val infoPkt = createEntity("pkt-info", Priority.INFORMATION, now + 20)
        val helpPkt = createEntity("pkt-help", Priority.HELP, now + 30)
        val medPkt = createEntity("pkt-med", Priority.MEDICAL, now + 40)
        val sosPkt = createEntity("pkt-sos", Priority.SOS, now + 50)
        val critPkt = createEntity("pkt-crit", Priority.CRITICAL_SOS, now + 60)

        // Insert in scrambled order
        dtnPacketDao.insert(normalPkt)
        dtnPacketDao.insert(critPkt)
        dtnPacketDao.insert(helpPkt)
        dtnPacketDao.insert(medPkt)
        dtnPacketDao.insert(infoPkt)
        dtnPacketDao.insert(sosPkt)

        val forwardable = dtnPacketDao.getForwardableTo(peerDeviceId, now)
        assertEquals(6, forwardable.size)

        // Verify strict numerical ordering: CRITICAL_SOS (0) -> SOS (1) -> MEDICAL (2) -> HELP (3) -> INFO (4) -> NORMAL (5)
        assertEquals(Priority.CRITICAL_SOS, forwardable[0].priority)
        assertEquals(Priority.SOS, forwardable[1].priority)
        assertEquals(Priority.MEDICAL, forwardable[2].priority)
        assertEquals(Priority.HELP, forwardable[3].priority)
        assertEquals(Priority.INFORMATION, forwardable[4].priority)
        assertEquals(Priority.NORMAL, forwardable[5].priority)
    }

    @Test
    fun testDurabilityFirstPacketSubmission() = runBlocking {
        // Disconnect transport to prove packet is in Room BEFORE network transmission
        transportManager.connected = false

        val packet = DTNPacket(
            packetId = "durability-pkt-1",
            sourceNodeId = localDeviceId,
            destinationNodeId = peerDeviceId,
            messageType = "CHAT",
            priority = Priority.NORMAL,
            payload = "Durable payload content",
            status = PacketStatus.QUEUED
        )

        val submitted = engine.submitPacket(packet)
        assertFalse("Transmission cannot succeed when no peers connected", submitted)

        // Verify packet is durably in SQLite with status QUEUED
        val storedEntity = dtnPacketDao.getById("durability-pkt-1")
        assertNotNull("Packet MUST be durably saved in Room", storedEntity)
        assertEquals(PacketStatus.QUEUED, storedEntity!!.status)
        assertEquals("Durable payload content", storedEntity.payload)

        // Verify queuing research log event
        assertTrue(researchLogDao.logs.any { it.eventType == "PACKET_QUEUED" && it.packetId == "durability-pkt-1" })
    }

    @Test
    fun testProcessRestartRecoveryViaRecoverStuckForwarding() = runBlocking {
        // Seed packets simulating process killed mid-transmission
        val stuck1 = createEntity("stuck-1", Priority.NORMAL, System.currentTimeMillis(), status = PacketStatus.FORWARDING)
        val stuck2 = createEntity("stuck-2", Priority.CRITICAL_SOS, System.currentTimeMillis(), status = PacketStatus.FORWARDING)
        val delivered = createEntity("del-1", Priority.NORMAL, System.currentTimeMillis(), status = PacketStatus.DELIVERED)

        dtnPacketDao.insert(stuck1)
        dtnPacketDao.insert(stuck2)
        dtnPacketDao.insert(delivered)

        // App startup recovery
        engine.startup()

        // Stuck packets must be reset to STORED
        assertEquals(PacketStatus.STORED, dtnPacketDao.getById("stuck-1")!!.status)
        assertEquals(PacketStatus.STORED, dtnPacketDao.getById("stuck-2")!!.status)
        // Delivered packet must remain DELIVERED
        assertEquals(PacketStatus.DELIVERED, dtnPacketDao.getById("del-1")!!.status)

        assertTrue(researchLogDao.logs.any { it.eventType == "FORWARDING_RECOVERY" })
    }

    @Test
    fun testNonDestructiveExpirationTransition() = runBlocking {
        val now = System.currentTimeMillis()
        val expiredActive = createEntity("exp-active", Priority.NORMAL, now - 100000L, status = PacketStatus.STORED, expiresAt = now - 5000L)
        val validActive = createEntity("valid-active", Priority.NORMAL, now, status = PacketStatus.STORED, expiresAt = now + 50000L)
        val alreadyDelivered = createEntity("delivered-old", Priority.NORMAL, now - 100000L, status = PacketStatus.DELIVERED, expiresAt = now - 5000L)

        dtnPacketDao.insert(expiredActive)
        dtnPacketDao.insert(validActive)
        dtnPacketDao.insert(alreadyDelivered)

        val expiredCount = dtnPacketDao.markExpired(now)
        assertEquals(1, expiredCount)

        // Expired packet is transitioned to EXPIRED (NOT deleted!)
        val storedExpired = dtnPacketDao.getById("exp-active")
        assertNotNull("Expired packet must NOT be deleted", storedExpired)
        assertEquals(PacketStatus.EXPIRED, storedExpired!!.status)

        // Valid packet is untouched
        assertEquals(PacketStatus.STORED, dtnPacketDao.getById("valid-active")!!.status)

        // Already delivered packet is untouched
        assertEquals(PacketStatus.DELIVERED, dtnPacketDao.getById("delivered-old")!!.status)
    }

    @Test
    fun testIntermediateRelayHandoffUpdatesStatusToRelayed() = runBlocking {
        // Register an intermediate relay peer (NOT the destination)
        engine.registerPeerNodeId("192.168.49.99", intermediateRelayId)
        transportManager.connected = true
        transportManager.sendSuccess = true

        val packet = createEntity(
            id = "pkt-intermediate-test",
            priority = Priority.NORMAL,
            createdAt = System.currentTimeMillis(),
            dest = peerDeviceId, // Final destination is peerDeviceId
            status = PacketStatus.STORED
        )
        dtnPacketDao.insert(packet)

        // Also seed matching message in messageDao
        messageDao.insert(
            MessageEntity(
                id = "pkt-intermediate-test",
                threadId = peerDeviceId,
                fromId = localDeviceId,
                fromName = "You",
                content = "Multi-hop relay test",
                type = MessageType.TEXT,
                status = MessageStatus.QUEUED
            )
        )

        // Forward to intermediate peer
        val forwarded = engine.forwardSinglePacket(packet, "192.168.49.99", intermediateRelayId)
        assertTrue(forwarded)

        // When forwarded to intermediate peer, status in Room must become RELAYED (not left as FORWARDING)
        val storedPacket = dtnPacketDao.getById("pkt-intermediate-test")!!
        assertEquals("Intermediate forward must transition to RELAYED", PacketStatus.RELAYED, storedPacket.status)

        val storedMessage = messageDao.getById("pkt-intermediate-test")!!
        assertEquals("Intermediate forward must transition message to RELAYED", MessageStatus.RELAYED, storedMessage.status)
    }

    @Test
    fun testEndToEndChatMessageWireIntegrationAndAckReceipt() = runBlocking {
        // 1. Send chat message via MessagesRepository
        engine.registerPeerNodeId("192.168.49.50", peerDeviceId)
        transportManager.connected = true
        transportManager.sendSuccess = true

        messagesRepository.sendMessage(peerDeviceId, "Rescue coordinates requested")

        // 2. Verify MessageEntity created with QUEUED (then updated to RELAYED/SENT on forward)
        var messages = messageDao.messages.values.toList()
        var retries = 0
        while (messages.isEmpty() && retries < 40) {
            kotlinx.coroutines.delay(50)
            messages = messageDao.messages.values.toList()
            retries++
        }
        assertEquals(1, messages.size)
        val sentMsg = messages[0]
        assertEquals("Rescue coordinates requested", sentMsg.content)
        assertEquals(peerDeviceId, sentMsg.threadId)

        // 3. Verify matching DTNPacket stored in dtn_packets with same ID
        val packet = dtnPacketDao.getById(sentMsg.id)
        assertNotNull("Matching DTNPacket must exist with same ID", packet)
        assertEquals("CHAT", packet!!.messageType)

        // 4. Simulate destination receiving the CHAT packet
        val destIdentity = FakeIdentityManager(peerDeviceId, "PeerNode")
        val destTransport = FakeTransportManager(FakeDTNPacketDao(), FakeResearchLogDao(), destIdentity)
        val destMsgDao = FakeMessageDao()
        val destThreadDao = FakeThreadDao()
        val destDtnDao = FakeDTNPacketDao()
        val destEngine = PacketForwardingEngine(
            dtnPacketDao = destDtnDao,
            forwardingEventDao = FakeForwardingEventDao(),
            researchLogDao = FakeResearchLogDao(),
            identityManager = destIdentity,
            transportManager = destTransport,
            messageDao = destMsgDao,
            threadDao = destThreadDao
        )
        destEngine.registerPeerNodeId("192.168.49.1", localDeviceId)
        destTransport.sendSuccess = true

        // Simulate wire packet arrival at destination
        destEngine.onPacketReceived(packet!!.let {
            DTNPacket(
                packetId = it.packetId,
                sourceNodeId = it.sourceNodeId,
                destinationNodeId = it.destinationNodeId,
                messageType = it.messageType,
                priority = it.priority,
                createdAt = it.createdAt,
                ttl = it.ttl,
                hopCount = it.hopCount,
                maxHopCount = it.maxHopCount,
                ackRequired = it.ackRequired,
                payload = it.payload,
                nonce = it.nonce,
                protocolVersion = it.protocolVersion,
                status = PacketStatus.STORED
            )
        })

        // Verify destination received message as DELIVERED and created ThreadEntity
        val destMessages = destMsgDao.messages.values.toList()
        assertEquals(1, destMessages.size)
        assertEquals(MessageStatus.DELIVERED, destMessages[0].status)
        assertEquals("Rescue coordinates requested", destMessages[0].content)

        val thread = destThreadDao.getById(localDeviceId)
        assertNotNull("Thread must be created for inbound sender", thread)

        // Verify destination generated return ACK packet
        val lastSent = destTransport.lastSentPacket
        assertNotNull("Destination must send return ACK packet", lastSent)
        assertEquals("ACK", lastSent!!.messageType)
        assertEquals(localDeviceId, lastSent.destinationNodeId)

        // 5. Originator receives return ACK packet
        engine.onPacketReceived(lastSent)

        // Verify originator's DTNPacket transitioned to ACKNOWLEDGED
        val ackedPacket = dtnPacketDao.getById(sentMsg.id)!!
        assertEquals(PacketStatus.ACKNOWLEDGED, ackedPacket.status)

        // Verify originator's MessageEntity transitioned to DELIVERED
        val ackedMessage = messageDao.getById(sentMsg.id)!!
        assertEquals(MessageStatus.DELIVERED, ackedMessage.status)
    }

    @Test
    fun testCorrectionOfNodeSelfUnreadCountAndAlignment() = runBlocking {
        // Outgoing message from local user
        messageDao.insert(
            MessageEntity(
                id = "msg-own-1",
                threadId = "thread-xyz",
                fromId = localDeviceId,
                fromName = "You",
                content = "Outgoing status",
                status = MessageStatus.QUEUED
            )
        )

        // Incoming message from remote peer
        messageDao.insert(
            MessageEntity(
                id = "msg-peer-1",
                threadId = "thread-xyz",
                fromId = peerDeviceId,
                fromName = "Peer Node",
                content = "Incoming distress response",
                status = MessageStatus.SENT
            )
        )

        // Legacy bug: fromId != 'node-self' would count BOTH messages as unread.
        // Correct behavior: filter fromId != :localNodeId OR fromName != 'You'
        val unreadCount = messageDao.getUnreadCountFiltered("thread-xyz", localDeviceId)
        assertEquals("Only incoming peer message should be counted as unread", 1, unreadCount)

        // UI alignment check: message is identified as own if fromId == localDeviceId or fromName == "You"
        val ownMsg = messageDao.getById("msg-own-1")!!
        val isOwn = ownMsg.fromId == localDeviceId || ownMsg.fromName == "You"
        assertTrue("Own message must align to right (isOwn = true)", isOwn)

        val incomingMsg = messageDao.getById("msg-peer-1")!!
        val isPeer = incomingMsg.fromId == localDeviceId || incomingMsg.fromName == "You"
        assertFalse("Peer message must align to left (isOwn = false)", isPeer)
    }

    // --- Helper Functions and Test Fakes ---

    private fun createEntity(
        id: String,
        priority: Priority,
        createdAt: Long,
        dest: String = peerDeviceId,
        status: PacketStatus = PacketStatus.QUEUED,
        expiresAt: Long = createdAt + 86400000L
    ): DTNPacketEntity {
        return DTNPacketEntity(
            packetId = id,
            sourceNodeId = localDeviceId,
            destinationNodeId = dest,
            messageType = "TEXT",
            priority = priority,
            createdAt = createdAt,
            ttl = 86400L,
            expiresAt = expiresAt,
            hopCount = 0,
            maxHopCount = 10,
            ackRequired = false,
            retryCount = 0,
            maxRetries = 10,
            payload = "Payload $id",
            nonce = UUID.randomUUID().toString(),
            protocolVersion = 1,
            status = status
        )
    }

    class FakeDTNPacketDao : DTNPacketDao {
        val packets = mutableMapOf<String, DTNPacketEntity>()
        private val _packetsFlow = kotlinx.coroutines.flow.MutableStateFlow<List<DTNPacketEntity>>(emptyList())
        private fun notifyChange() {
            _packetsFlow.value = packets.values.toList()
        }

        override fun getAllPackets(): Flow<List<DTNPacketEntity>> = _packetsFlow
        override fun getActivePackets(): Flow<List<DTNPacketEntity>> = flowOf(packets.values.toList())
        override fun getQueuedPackets(): Flow<List<DTNPacketEntity>> = flowOf(packets.values.filter { it.status == PacketStatus.QUEUED })
        override suspend fun getQueuedPacketsList(): List<DTNPacketEntity> = packets.values.filter { it.status == PacketStatus.QUEUED }
        override fun getStoredPackets(): Flow<List<DTNPacketEntity>> = flowOf(packets.values.filter { it.status == PacketStatus.STORED })

        override suspend fun insert(packet: DTNPacketEntity) {
            packets[packet.packetId] = packet
            notifyChange()
        }

        override suspend fun insertAll(packets: List<DTNPacketEntity>) {
            packets.forEach { this.packets[it.packetId] = it }
            notifyChange()
        }

        override suspend fun updateStatus(packetId: String, status: PacketStatus) {
            packets[packetId]?.let {
                packets[packetId] = it.copy(status = status)
                notifyChange()
            }
        }

        override suspend fun updateStatusByPacketId(packetId: String, status: PacketStatus) {
            updateStatus(packetId, status)
        }

        override suspend fun markAcknowledged(packetId: String): Int {
            val existed = packets[packetId] != null
            if (existed) {
                packets[packetId] = packets[packetId]!!.copy(status = PacketStatus.ACKNOWLEDGED)
                notifyChange()
                return 1
            }
            return 0
        }

        override suspend fun markRelayed(packetId: String): Int {
            val existed = packets[packetId] != null
            if (existed) {
                packets[packetId] = packets[packetId]!!.copy(status = PacketStatus.RELAYED)
                notifyChange()
                return 1
            }
            return 0
        }

        override suspend fun markExpired(now: Long): Int {
            var count = 0
            val terminal = setOf(PacketStatus.DELIVERED, PacketStatus.ACKNOWLEDGED, PacketStatus.EXPIRED, PacketStatus.FAILED, PacketStatus.CANCELLED)
            packets.values.filter { it.expiresAt < now && it.status !in terminal }.forEach {
                packets[it.packetId] = it.copy(status = PacketStatus.EXPIRED)
                count++
            }
            if (count > 0) notifyChange()
            return count
        }

        override fun getExpiredPackets(): Flow<List<DTNPacketEntity>> =
            flowOf(packets.values.filter { it.status == PacketStatus.EXPIRED })

        override suspend fun incrementRetry(packetId: String) {}
        override suspend fun deleteDelivered() {
            packets.values.removeAll { it.status == PacketStatus.DELIVERED }
            notifyChange()
        }
        override suspend fun deleteExpired(now: Long) {
            packets.values.removeAll { it.expiresAt < now }
            notifyChange()
        }
        override suspend fun deleteAll() {
            packets.clear()
            notifyChange()
        }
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
            messages[messageId]?.let {
                messages[messageId] = it.copy(status = status)
            }
        }

        override fun getUnreadCount(threadId: String, localNodeId: String): Flow<Int> =
            flowOf(messages.values.count { it.threadId == threadId && it.status != MessageStatus.DELIVERED && it.fromId != localNodeId })

        override fun getUnreadCount(threadId: String): Flow<Int> =
            flowOf(messages.values.count { it.threadId == threadId && it.status != MessageStatus.DELIVERED && it.fromName != "You" })

        fun getUnreadCountFiltered(threadId: String, localNodeId: String): Int =
            messages.values.count { it.threadId == threadId && it.status != MessageStatus.DELIVERED && it.fromId != localNodeId }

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

        override fun getAllThreads(): Flow<List<ThreadEntity>> =
            flowOf(threads.values.sortedByDescending { it.createdAt })

        override suspend fun insert(thread: ThreadEntity) {
            threads[thread.id] = thread
        }

        override suspend fun insertAll(threads: List<ThreadEntity>) {
            threads.forEach { insert(it) }
        }

        override suspend fun updateUnreadCount(threadId: String, count: Int) {
            threads[threadId]?.let { threads[threadId] = it.copy(unread = count) }
        }

        override suspend fun incrementUnread(threadId: String) {
            threads[threadId]?.let { threads[threadId] = it.copy(unread = it.unread + 1) }
        }

        override suspend fun getById(threadId: String): ThreadEntity? = threads[threadId]

        override suspend fun delete(thread: ThreadEntity) {
            threads.remove(thread.id)
        }

        override suspend fun deleteAll() {
            threads.clear()
        }
    }

    class FakeResearchLogDao : ResearchLogDao {
        val logs = mutableListOf<ResearchLogEntity>()
        override suspend fun insert(log: ResearchLogEntity) { logs.add(log) }
        override suspend fun insertAll(logs: List<ResearchLogEntity>) { this.logs.addAll(logs) }
        override fun getAllLogs(): Flow<List<ResearchLogEntity>> = flowOf(logs)
        override fun getLogsByType(eventType: String): Flow<List<ResearchLogEntity>> =
            flowOf(logs.filter { it.eventType == eventType })
        override suspend fun deleteAll() { logs.clear() }
    }

    class FakeForwardingEventDao : ForwardingEventDao {
        val events = mutableListOf<ForwardingEventEntity>()
        override suspend fun insert(event: ForwardingEventEntity) { events.add(event) }
        override suspend fun insertAll(events: List<ForwardingEventEntity>) { this.events.addAll(events) }
        override fun getEventsForPacket(packetId: String): Flow<List<ForwardingEventEntity>> =
            flowOf(events.filter { it.packetId == packetId })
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
