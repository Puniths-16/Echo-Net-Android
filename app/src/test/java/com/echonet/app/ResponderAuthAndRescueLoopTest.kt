package com.echonet.app

import com.echonet.app.data.local.ai.InferenceBackendType
import com.echonet.app.data.local.ai.ModelFormat
import com.echonet.app.data.local.ai.ModelRepository
import com.echonet.app.data.local.ai.QWEN3_0_6B_MANIFEST
import com.echonet.app.data.local.db.dao.MessageDao
import com.echonet.app.data.local.db.dao.ThreadDao
import com.echonet.app.data.local.db.entity.MessageEntity
import com.echonet.app.data.local.db.entity.ThreadEntity
import com.echonet.app.data.local.db.entity.toEntity
import com.echonet.app.data.local.identity.ResponderActivationResult
import com.echonet.app.data.local.identity.ResponderAuthManager
import com.echonet.app.data.local.mesh.AckPayload
import com.echonet.app.data.local.mesh.ChatPayload
import com.echonet.app.data.local.mesh.PacketForwardingEngine
import com.echonet.app.data.local.mesh.RescueMeshEvent
import com.echonet.app.data.local.mesh.SosPayload
import com.echonet.app.data.model.DTNPacket
import com.echonet.app.data.model.MessageStatus
import com.echonet.app.data.model.MessageType
import com.echonet.app.data.model.PacketStatus
import com.echonet.app.data.model.Priority
import com.google.gson.Gson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import java.util.UUID

class ResponderAuthAndRescueLoopTest {

    private val gson = Gson()

    @Test
    fun responderAuth_validPasscodeUnlocksRoleAndWrongOrForgedTokensFail() = runBlocking {
        val manager = ResponderAuthManager()
        assertFalse(manager.isVerifiedRescueTeam())

        // Wrong passcode fails
        val wrongResult = manager.activateWithPasscode("WRONG-CODE-123")
        assertTrue(wrongResult is ResponderActivationResult.Failure)
        assertFalse(manager.isVerifiedRescueTeam())

        // Forged signed certificate token fails ECDSA verification
        val forgedSig = Base64.getEncoder().encodeToString("forged-signature-bytes".toByteArray())
        val forgedResult = manager.activateWithPasscode(
            "${ResponderAuthManager.SIGNED_TEST_CERT_PAYLOAD}::$forgedSig"
        )
        assertTrue(forgedResult is ResponderActivationResult.Failure)
        assertFalse(manager.isVerifiedRescueTeam())

        // Valid prototype passcode verifies pre-signed ECDSA P-256 issuer cert offline
        val successResult = manager.activateWithPasscode(
            ResponderAuthManager.TEST_PASSCODE,
            customUnitLabel = "Medical Team Echo-1"
        )
        assertTrue(successResult is ResponderActivationResult.Success)
        assertTrue(manager.isVerifiedRescueTeam())
        assertEquals("Medical Team Echo-1", manager.currentResponderLabel())

        // Sign an ACK payload and verify tampering fails
        val ts = System.currentTimeMillis()
        val bundle = manager.signAckPayload(
            originalPacketId = "sos-123",
            originalSenderId = "citizen-abc",
            responderNodeId = "responder-xyz",
            acknowledgedAt = ts
        )
        assertNotNull(bundle)
        assertTrue(
            ResponderAuthManager.verifyAckSignatureStatic(
                originalPacketId = "sos-123",
                originalSenderId = "citizen-abc",
                responderNodeId = "responder-xyz",
                acknowledgedAt = ts,
                responderCredentialType = bundle!!.responderCredentialType,
                responderPublicKeyB64 = bundle.responderPublicKeyB64,
                responderSignatureB64 = bundle.responderSignatureB64
            )
        )
        assertFalse(
            "Tampered SOS packetId must fail ECDSA verification",
            ResponderAuthManager.verifyAckSignatureStatic(
                originalPacketId = "sos-tampered",
                originalSenderId = "citizen-abc",
                responderNodeId = "responder-xyz",
                acknowledgedAt = ts,
                responderCredentialType = bundle.responderCredentialType,
                responderPublicKeyB64 = bundle.responderPublicKeyB64,
                responderSignatureB64 = bundle.responderSignatureB64
            )
        )
    }

    @Test
    fun intermediateRelayStoresAndForwardsSosWithoutFabricatingAck() = runBlocking {
        val dtnDao = PacketForwardingEngineTest.FakeDTNPacketDao()
        val forwardingDao = PacketForwardingEngineTest.FakeForwardingEventDao()
        val logDao = PacketForwardingEngineTest.FakeResearchLogDao()
        val relayIdentity = PacketForwardingEngineTest.FakeIdentityManager("relay-node-2")
        val transport = PacketForwardingEngineTest.FakeTransportManager(dtnDao, logDao, relayIdentity)
        val nonResponderAuth = ResponderAuthManager() // Not verified as Rescue Team

        val relayEngine = PacketForwardingEngine(
            dtnPacketDao = dtnDao,
            forwardingEventDao = forwardingDao,
            researchLogDao = logDao,
            identityManager = relayIdentity,
            transportManager = transport,
            responderAuthManager = nonResponderAuth
        )

        val sosPacket = DTNPacket(
            packetId = "sos-pkt-1",
            sourceNodeId = "citizen-node-1",
            destinationNodeId = "BROADCAST",
            messageType = PacketForwardingEngine.MESSAGE_TYPE_SOS,
            priority = Priority.CRITICAL_SOS,
            ttl = 86400L,
            maxHopCount = 10,
            ackRequired = true,
            payload = gson.toJson(SosPayload(category = "Medical", senderNodeName = "Citizen Phone"))
        )

        relayEngine.onPacketReceived(sosPacket, peerIp = "192.168.49.10")

        // Intermediate relay must store packet and MUST NOT emit an ACK or RESCUE_ACK_SENT
        val stored = dtnDao.getById("sos-pkt-1")
        assertNotNull(stored)
        assertFalse(transport.sentPackets.any { it.second.messageType == PacketForwardingEngine.MESSAGE_TYPE_ACK })
        assertFalse(logDao.logs.any { it.eventType == "RESCUE_ACK_SENT" })
    }

    @Test
    fun unsignedSosAckIsRejectedWhileSignedRescueAckConfirmsSos() = runBlocking {
        val dtnDao = PacketForwardingEngineTest.FakeDTNPacketDao()
        val forwardingDao = PacketForwardingEngineTest.FakeForwardingEventDao()
        val logDao = PacketForwardingEngineTest.FakeResearchLogDao()
        val messageDao = FakeMessageDao()
        val citizenIdentity = PacketForwardingEngineTest.FakeIdentityManager("citizen-node-1")
        val transport = PacketForwardingEngineTest.FakeTransportManager(dtnDao, logDao, citizenIdentity)
        val citizenAuth = ResponderAuthManager()

        val citizenEngine = PacketForwardingEngine(
            dtnPacketDao = dtnDao,
            forwardingEventDao = forwardingDao,
            researchLogDao = logDao,
            identityManager = citizenIdentity,
            transportManager = transport,
            messageDao = messageDao,
            responderAuthManager = citizenAuth
        )

        val sosId = "sos-critical-99"
        val sosEntity = DTNPacket(
            packetId = sosId,
            sourceNodeId = "citizen-node-1",
            destinationNodeId = "BROADCAST",
            messageType = PacketForwardingEngine.MESSAGE_TYPE_SOS,
            priority = Priority.CRITICAL_SOS,
            ackRequired = true,
            payload = gson.toJson(SosPayload(category = "Trapped"))
        ).toEntity(status = PacketStatus.RELAYED)
        dtnDao.insert(sosEntity)

        // 1. Unsigned ACK pretending to confirm SOS must be rejected
        val fakeUnsignedAck = DTNPacket(
            packetId = UUID.randomUUID().toString(),
            sourceNodeId = "rogue-relay",
            destinationNodeId = "citizen-node-1",
            messageType = PacketForwardingEngine.MESSAGE_TYPE_ACK,
            priority = Priority.CRITICAL_SOS,
            payload = gson.toJson(AckPayload(originalPacketId = sosId, originalSenderId = "citizen-node-1", responderName = "Fake"))
        )
        citizenEngine.onPacketReceived(fakeUnsignedAck)
        assertEquals(PacketStatus.RELAYED, dtnDao.getById(sosId)?.status)
        assertTrue(logDao.logs.any { it.eventType == "UNVERIFIED_SOS_ACK_REJECTED" })

        // 2. Cryptographically signed Rescue ACK from verified responder is accepted
        val responderAuth = ResponderAuthManager()
        assertTrue(responderAuth.activateWithPasscode(ResponderAuthManager.TEST_PASSCODE, "Alpha Rescue") is ResponderActivationResult.Success)

        val responderIdentity = PacketForwardingEngineTest.FakeIdentityManager("responder-node-7")
        val responderDtn = PacketForwardingEngineTest.FakeDTNPacketDao()
        val responderLogs = PacketForwardingEngineTest.FakeResearchLogDao()
        val responderTransport = PacketForwardingEngineTest.FakeTransportManager(responderDtn, responderLogs, responderIdentity)
        val responderEngine = PacketForwardingEngine(
            dtnPacketDao = responderDtn,
            forwardingEventDao = PacketForwardingEngineTest.FakeForwardingEventDao(),
            researchLogDao = responderLogs,
            identityManager = responderIdentity,
            transportManager = responderTransport,
            responderAuthManager = responderAuth
        )
        // Make transport connected so submitPacket pushes ACK out
        responderEngine.registerPeerNodeId("192.168.49.1", "citizen-node-1")

        val emittedEvents = mutableListOf<RescueMeshEvent>()
        val job = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            citizenEngine.rescueEvents.first {
                emittedEvents.add(it)
                it is RescueMeshEvent.VerifiedRescueAck
            }
        }

        val sent = responderEngine.sendRescueAcknowledgement(sosId, "citizen-node-1")
        assertTrue(sent)
        val ackWirePacket = responderTransport.sentPackets.last().second

        citizenEngine.onPacketReceived(ackWirePacket)
        kotlinx.coroutines.withTimeout(5_000L) { job.join() }

        assertEquals(PacketStatus.ACKNOWLEDGED, dtnDao.getById(sosId)?.status)
        assertTrue(logDao.logs.any { it.eventType == "RESCUE_ACK_VERIFIED" })
        val verifiedEvent = emittedEvents.filterIsInstance<RescueMeshEvent.VerifiedRescueAck>().firstOrNull()
        assertNotNull(verifiedEvent)
        assertEquals(sosId, verifiedEvent!!.sosPacketId)
        assertEquals("Alpha Rescue", verifiedEvent.responderName)
    }

    @Test
    fun rescueHelpRouting_createsResponderInboxThreadAndRoutesReplyToRescueDispatch() = runBlocking {
        // Citizen sends to DESTINATION_RESCUE_TEAM -> Responder inbox receives under rescue_citizen_<id>
        val rescueDtn = PacketForwardingEngineTest.FakeDTNPacketDao()
        val rescueMsgs = FakeMessageDao()
        val rescueThreads = FakeThreadDao()
        val rescueAuth = ResponderAuthManager().apply {
            activateWithPasscode(ResponderAuthManager.TEST_PASSCODE, "Rescue Command")
        }
        val rescueId = PacketForwardingEngineTest.FakeIdentityManager("responder-node-1")
        val rescueEngine = PacketForwardingEngine(
            dtnPacketDao = rescueDtn,
            forwardingEventDao = PacketForwardingEngineTest.FakeForwardingEventDao(),
            researchLogDao = PacketForwardingEngineTest.FakeResearchLogDao(),
            identityManager = rescueId,
            transportManager = PacketForwardingEngineTest.FakeTransportManager(rescueDtn, PacketForwardingEngineTest.FakeResearchLogDao(), rescueId),
            messageDao = rescueMsgs,
            threadDao = rescueThreads,
            responderAuthManager = rescueAuth
        )

        val citizenHelpPacket = DTNPacket(
            packetId = "help-pkt-1",
            sourceNodeId = "citizen-55",
            destinationNodeId = PacketForwardingEngine.DESTINATION_RESCUE_TEAM,
            messageType = PacketForwardingEngine.MESSAGE_TYPE_CHAT,
            priority = Priority.HELP,
            payload = gson.toJson(
                ChatPayload(
                    messageId = "msg-help-1",
                    threadId = PacketForwardingEngine.THREAD_RESCUE_DISPATCH,
                    senderName = "Citizen 55",
                    content = "Need clean water at 3rd street shelter"
                )
            )
        )

        rescueEngine.onPacketReceived(citizenHelpPacket)

        val expectedThreadId = "${PacketForwardingEngine.RESCUE_CITIZEN_THREAD_PREFIX}citizen-55"
        val createdThread = rescueThreads.getById(expectedThreadId)
        assertNotNull("Rescue inbox must create per-citizen thread", createdThread)
        assertEquals("Help: Citizen 55", createdThread!!.name)
        assertEquals("Need clean water at 3rd street shelter", rescueMsgs.getById("msg-help-1")?.content)

        // Responder replies back using THREAD_RESCUE_DISPATCH wire threadId -> Citizen receives in rescue_dispatch
        val citizenMsgs = FakeMessageDao()
        val citizenThreads = FakeThreadDao()
        val citizenDtn = PacketForwardingEngineTest.FakeDTNPacketDao()
        val citizenId = PacketForwardingEngineTest.FakeIdentityManager("citizen-55")
        val citizenEngine = PacketForwardingEngine(
            dtnPacketDao = citizenDtn,
            forwardingEventDao = PacketForwardingEngineTest.FakeForwardingEventDao(),
            researchLogDao = PacketForwardingEngineTest.FakeResearchLogDao(),
            identityManager = citizenId,
            transportManager = PacketForwardingEngineTest.FakeTransportManager(citizenDtn, PacketForwardingEngineTest.FakeResearchLogDao(), citizenId),
            messageDao = citizenMsgs,
            threadDao = citizenThreads,
            responderAuthManager = ResponderAuthManager()
        )

        val replyPacket = DTNPacket(
            packetId = "reply-pkt-1",
            sourceNodeId = "responder-node-1",
            destinationNodeId = "citizen-55",
            messageType = PacketForwardingEngine.MESSAGE_TYPE_CHAT,
            priority = Priority.HELP,
            payload = gson.toJson(
                ChatPayload(
                    messageId = "msg-reply-1",
                    threadId = PacketForwardingEngine.THREAD_RESCUE_DISPATCH,
                    senderName = "Rescue Command",
                    content = "Supplies en route to 3rd street."
                )
            )
        )
        citizenEngine.onPacketReceived(replyPacket)

        val dispatchThread = citizenThreads.getById(PacketForwardingEngine.THREAD_RESCUE_DISPATCH)
        assertNotNull("Citizen must receive reply in rescue_dispatch thread", dispatchThread)
        assertEquals("Rescue: Rescue Command", dispatchThread!!.name)
        assertEquals("Supplies en route to 3rd street.", citizenMsgs.getById("msg-reply-1")?.content)
    }

    @Test
    fun qwen3LlamaCppManifestAndFastGgufMagicCheckAreConsistent() {
        assertEquals(InferenceBackendType.LLAMA_CPP, QWEN3_0_6B_MANIFEST.inferenceBackend)
        assertEquals(ModelFormat.GGUF, QWEN3_0_6B_MANIFEST.modelFormat)
        assertEquals(4096, QWEN3_0_6B_MANIFEST.contextWindow)
        assertTrue(ModelRepository.isGgufMagic(byteArrayOf(0x47, 0x47, 0x55, 0x46, 0x03)))
        assertFalse(ModelRepository.isGgufMagic(byteArrayOf(0x50, 0x4B, 0x03, 0x04)))
        assertFalse(ModelRepository.isGgufMagic(byteArrayOf(0x47, 0x47, 0x55)))
    }

    private class FakeMessageDao : MessageDao {
        private val items = mutableMapOf<String, MessageEntity>()
        private val flow = MutableStateFlow<List<MessageEntity>>(emptyList())

        override fun getMessagesByThread(threadId: String): Flow<List<MessageEntity>> = flow
        override fun getRecentMessages(limit: Int): Flow<List<MessageEntity>> = flow
        override suspend fun insert(message: MessageEntity) {
            items[message.id] = message
            flow.value = items.values.sortedByDescending { it.timestamp }
        }
        override suspend fun insertAll(messages: List<MessageEntity>) { messages.forEach { insert(it) } }
        override suspend fun updateStatus(messageId: String, status: MessageStatus) {
            items[messageId]?.let { items[messageId] = it.copy(status = status) }
            flow.value = items.values.sortedByDescending { it.timestamp }
        }
        override fun getUnreadCount(threadId: String, localNodeId: String): Flow<Int> = MutableStateFlow(0)
        override fun getUnreadCount(threadId: String): Flow<Int> = MutableStateFlow(0)
        override suspend fun markExpired(messageId: String) {}
        override suspend fun getByStatus(status: MessageStatus): List<MessageEntity> = items.values.filter { it.status == status }
        override suspend fun deleteByThread(threadId: String) {
            items.values.removeAll { it.threadId == threadId }
        }
        override suspend fun deleteAll() { items.clear() }
        override suspend fun getById(messageId: String): MessageEntity? = items[messageId]
    }

    private class FakeThreadDao : ThreadDao {
        private val threads = mutableMapOf<String, ThreadEntity>()
        private val flow = MutableStateFlow<List<ThreadEntity>>(emptyList())

        override fun getAllThreads(): Flow<List<ThreadEntity>> = flow
        override suspend fun insert(thread: ThreadEntity) {
            threads[thread.id] = thread
            flow.value = threads.values.toList()
        }
        override suspend fun insertAll(threads: List<ThreadEntity>) { threads.forEach { insert(it) } }
        override suspend fun updateUnreadCount(threadId: String, count: Int) {
            threads[threadId]?.let { threads[threadId] = it.copy(unread = count) }
        }
        override suspend fun incrementUnread(threadId: String) {
            threads[threadId]?.let { threads[threadId] = it.copy(unread = it.unread + 1) }
        }
        override suspend fun getById(threadId: String): ThreadEntity? = threads[threadId]
        override suspend fun delete(thread: ThreadEntity) { threads.remove(thread.id) }
        override suspend fun deleteAll() { threads.clear() }
    }
}
