package com.echonet.app

import com.echonet.app.data.local.ai.QWEN3_0_6B_MANIFEST
import com.echonet.app.data.local.db.dao.MessageDao
import com.echonet.app.data.local.db.dao.ThreadDao
import com.echonet.app.data.local.db.entity.MessageEntity
import com.echonet.app.data.local.db.entity.ThreadEntity
import com.echonet.app.data.local.db.entity.toEntity
import com.echonet.app.data.local.identity.ResponderActivationResult
import com.echonet.app.data.local.identity.ResponderAuthManager
import com.echonet.app.data.local.mesh.ChatPayload
import com.echonet.app.data.local.mesh.PacketForwardingEngine
import com.echonet.app.data.local.mesh.SosPayload
import com.echonet.app.data.model.DTNPacket
import com.echonet.app.data.model.MessageStatus
import com.echonet.app.data.model.Priority
import com.echonet.app.data.repository.MessagesRepository
import com.google.gson.Gson
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RescueMessagesAndDtnTtlTest {

    private val gson = Gson()

    @Test
    fun dtnTtlPolicyEnforces30MinutesForSosAnd24HoursForNormalMessages() = runBlocking {
        assertEquals(1800L, PacketForwardingEngine.SOS_TTL_SECONDS)
        assertEquals(86400L, PacketForwardingEngine.NORMAL_TTL_SECONDS)

        val now = 1_700_000_000_000L
        val sosEntity = DTNPacket(
            packetId = "sos-ttl-1",
            sourceNodeId = "citizen-1",
            destinationNodeId = "BROADCAST",
            messageType = PacketForwardingEngine.MESSAGE_TYPE_SOS,
            priority = Priority.CRITICAL_SOS,
            ttl = 86400L,
            createdAt = now,
            payload = gson.toJson(SosPayload(category = "Medical"))
        ).toEntity()

        assertEquals(1800L, sosEntity.ttl)
        assertEquals(now + 1_800_000L, sosEntity.expiresAt)

        val normalEntity = DTNPacket(
            packetId = "chat-ttl-1",
            sourceNodeId = "citizen-1",
            destinationNodeId = "peer-2",
            messageType = PacketForwardingEngine.MESSAGE_TYPE_CHAT,
            priority = Priority.NORMAL,
            ttl = 86400L,
            createdAt = now,
            payload = gson.toJson(
                ChatPayload(
                    messageId = "m-1",
                    threadId = "peer-2",
                    senderName = "Alice",
                    content = "Hello"
                )
            )
        ).toEntity()

        assertEquals(86400L, normalEntity.ttl)
        assertEquals(now + 86_400_000L, normalEntity.expiresAt)

        // Incoming SOS created > 30 min ago must be rejected as EXPIRED even if sender passed 24h TTL
        val dtnDao = PacketForwardingEngineTest.FakeDTNPacketDao()
        val forwardingDao = PacketForwardingEngineTest.FakeForwardingEventDao()
        val logDao = PacketForwardingEngineTest.FakeResearchLogDao()
        val identity = PacketForwardingEngineTest.FakeIdentityManager("rescue-1")
        val transport = PacketForwardingEngineTest.FakeTransportManager(dtnDao, logDao, identity)
        val engine = PacketForwardingEngine(
            dtnPacketDao = dtnDao,
            forwardingEventDao = forwardingDao,
            researchLogDao = logDao,
            identityManager = identity,
            transportManager = transport
        )

        val staleSos = DTNPacket(
            packetId = "stale-sos-31m",
            sourceNodeId = "citizen-99",
            destinationNodeId = "BROADCAST",
            messageType = PacketForwardingEngine.MESSAGE_TYPE_SOS,
            priority = Priority.CRITICAL_SOS,
            ttl = 86400L,
            createdAt = System.currentTimeMillis() - (31 * 60 * 1000L),
            payload = gson.toJson(SosPayload(category = "Trapped"))
        )
        engine.onPacketReceived(staleSos)

        assertNull("SOS older than 30 min should not remain in active DTN queue", dtnDao.getById("stale-sos-31m"))
        assertTrue(logDao.logs.any { it.eventType == "PACKET_EXPIRED" })
    }

    @Test
    fun rescueTeamHidesSosThreadsWhilePreservingCitizenHelpChatsInMessagesTab() = runBlocking {
        val dtnDao = PacketForwardingEngineTest.FakeDTNPacketDao()
        val forwardingDao = PacketForwardingEngineTest.FakeForwardingEventDao()
        val logDao = PacketForwardingEngineTest.FakeResearchLogDao()
        val msgDao = InMemoryMessageDao()
        val threadDao = InMemoryThreadDao()
        val responderAuth = ResponderAuthManager()
        val activation = responderAuth.activateWithPasscode(ResponderAuthManager.TEST_PASSCODE, "Rescue Unit 1")
        assertTrue(activation is ResponderActivationResult.Success)

        val identity = PacketForwardingEngineTest.FakeIdentityManager("rescue-unit-1")
        val transport = PacketForwardingEngineTest.FakeTransportManager(dtnDao, logDao, identity)
        val engine = PacketForwardingEngine(
            dtnPacketDao = dtnDao,
            forwardingEventDao = forwardingDao,
            researchLogDao = logDao,
            identityManager = identity,
            transportManager = transport,
            messageDao = msgDao,
            threadDao = threadDao,
            responderAuthManager = responderAuth
        )

        // Pre-seed SOS threads to verify Rescue Team filtering hides SOS-only threads
        threadDao.insert(
            ThreadEntity(
                id = "emergency_sos",
                name = "Emergency SOS",
                participants = listOf("BROADCAST"),
                unread = 1,
                isGroup = true
            )
        )
        threadDao.insert(
            ThreadEntity(
                id = "legacy-sos",
                name = "SOS: Old Beacon",
                participants = listOf("citizen-1"),
                unread = 1,
                isGroup = false
            )
        )

        // 1. Raw SOS beacon arrives -> stored in DTN queue for Rescue Dispatch, NO empty "SOS: ..." thread created
        val incomingSos = DTNPacket(
            packetId = "sos-beacon-77",
            sourceNodeId = "citizen-77",
            destinationNodeId = "BROADCAST",
            messageType = PacketForwardingEngine.MESSAGE_TYPE_SOS,
            priority = Priority.CRITICAL_SOS,
            ttl = 1800L,
            payload = gson.toJson(SosPayload(category = "Flood", senderNodeName = "Citizen 77"))
        )
        engine.onPacketReceived(incomingSos)

        assertNotNull("SOS beacon should remain in DTN queue for Rescue Dispatch", dtnDao.getById("sos-beacon-77"))
        assertNull("SOS beacon must NOT create a chat thread in ThreadDao", threadDao.getById("sos_citizen-77"))

        // 2. Citizen sends direct help chat message to Rescue Team -> MUST appear in ThreadDao & MessagesRepository
        val incomingHelp = DTNPacket(
            packetId = "help-chat-88",
            sourceNodeId = "citizen-88",
            destinationNodeId = PacketForwardingEngine.DESTINATION_RESCUE_TEAM,
            messageType = PacketForwardingEngine.MESSAGE_TYPE_CHAT,
            priority = Priority.HELP,
            payload = gson.toJson(
                ChatPayload(
                    messageId = "msg-88",
                    threadId = PacketForwardingEngine.THREAD_RESCUE_DISPATCH,
                    senderName = "Citizen 88",
                    content = "We need medical kit at Gate 4"
                )
            )
        )
        engine.onPacketReceived(incomingHelp)

        val repo = MessagesRepository(
            messageDao = msgDao,
            threadDao = threadDao,
            identityManager = identity,
            dtnPacketDao = dtnDao,
            packetForwardingEngine = engine,
            responderAuthManager = responderAuth
        )

        val visibleThreads = repo.state.first { state ->
            state.threads.any { it.id == "${PacketForwardingEngine.RESCUE_CITIZEN_THREAD_PREFIX}citizen-88" }
        }.threads

        assertFalse(visibleThreads.any { it.id == "emergency_sos" })
        assertFalse(visibleThreads.any { it.name.startsWith("SOS:") })
        val helpThread = visibleThreads.first { it.id == "${PacketForwardingEngine.RESCUE_CITIZEN_THREAD_PREFIX}citizen-88" }
        assertEquals("Help: Citizen 88", helpThread.name)
        assertEquals("We need medical kit at Gate 4", helpThread.lastMessage?.content)
    }

    @Test
    fun qwenManifestPointsToHuggingFaceGgufResolveUrl() {
        assertTrue(QWEN3_0_6B_MANIFEST.downloadUrl.startsWith("https://huggingface.co/"))
        assertTrue(QWEN3_0_6B_MANIFEST.downloadUrl.endsWith(".gguf"))
    }

    private class InMemoryMessageDao : MessageDao {
        private val items = linkedMapOf<String, MessageEntity>()
        private val flow = MutableStateFlow<List<MessageEntity>>(emptyList())

        override fun getMessagesByThread(threadId: String): Flow<List<MessageEntity>> =
            flow.map { list -> list.filter { it.threadId == threadId } }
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
            flow.value = items.values.sortedByDescending { it.timestamp }
        }
        override suspend fun deleteAll() {
            items.clear()
            flow.value = emptyList()
        }
        override suspend fun getById(messageId: String): MessageEntity? = items[messageId]
    }

    private class InMemoryThreadDao : ThreadDao {
        private val threads = linkedMapOf<String, ThreadEntity>()
        private val flow = MutableStateFlow<List<ThreadEntity>>(emptyList())

        override fun getAllThreads(): Flow<List<ThreadEntity>> = flow
        override suspend fun insert(thread: ThreadEntity) {
            threads[thread.id] = thread
            flow.value = threads.values.toList()
        }
        override suspend fun insertAll(threads: List<ThreadEntity>) { threads.forEach { insert(it) } }
        override suspend fun updateUnreadCount(threadId: String, count: Int) {
            threads[threadId]?.let { threads[threadId] = it.copy(unread = count) }
            flow.value = threads.values.toList()
        }
        override suspend fun incrementUnread(threadId: String) {
            threads[threadId]?.let { threads[threadId] = it.copy(unread = it.unread + 1) }
            flow.value = threads.values.toList()
        }
        override suspend fun getById(threadId: String): ThreadEntity? = threads[threadId]
        override suspend fun delete(thread: ThreadEntity) {
            threads.remove(thread.id)
            flow.value = threads.values.toList()
        }
        override suspend fun deleteAll() {
            threads.clear()
            flow.value = emptyList()
        }
    }
}
