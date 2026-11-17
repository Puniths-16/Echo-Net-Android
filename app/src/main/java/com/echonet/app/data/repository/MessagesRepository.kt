package com.echonet.app.data.repository

import com.echonet.app.data.local.db.dao.DTNPacketDao
import com.echonet.app.data.local.db.dao.MessageDao
import com.echonet.app.data.local.db.dao.ThreadDao
import com.echonet.app.data.local.db.entity.MessageEntity
import com.echonet.app.data.local.db.entity.ThreadEntity
import com.echonet.app.data.local.db.entity.toEntity
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.local.mesh.ChatPayload
import com.echonet.app.data.local.mesh.PacketForwardingEngine
import com.echonet.app.data.model.*
import com.google.gson.Gson
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import javax.inject.Inject
import javax.inject.Singleton
import java.util.UUID

data class MessagesState(
    val threads: List<MessageThread> = emptyList(),
    val messages: Map<String, List<Message>> = emptyMap()
)

@Singleton
class MessagesRepository @Inject constructor(
    private val messageDao: MessageDao,
    private val threadDao: ThreadDao,
    private val identityManager: IdentityManager? = null,
    private val dtnPacketDao: DTNPacketDao? = null,
    private val packetForwardingEngine: PacketForwardingEngine? = null
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val _state = MutableStateFlow(MessagesState())
    val state: StateFlow<MessagesState> = _state.asStateFlow()
    private val gson = Gson()

    // Direct Room flows for real-time updates
    val threadsFlow: Flow<List<ThreadEntity>> = threadDao.getAllThreads()

    fun messagesFlow(threadId: String): Flow<List<MessageEntity>> = messageDao.getMessagesByThread(threadId)

    init {
        // Sync threads from Room into MessagesState for backward compatibility
        scope.launch {
            threadDao.getAllThreads().collect { entities ->
                val threads = entities.map { entity ->
                    val lastMsg = getLastMessage(entity.id)
                    entity.toMessageThread(lastMsg)
                }
                _state.update { it.copy(threads = threads.sortedByDescending { t -> t.lastMessage?.timestamp ?: 0L }) }
            }
        }
    }

    private suspend fun getLastMessage(threadId: String): Message? {
        val msgs = messageDao.getMessagesByThread(threadId).firstOrNull() ?: emptyList()
        return msgs.maxByOrNull { it.timestamp }?.toMessage()
    }

    suspend fun getCurrentDeviceId(): String = identityManager?.getDeviceId() ?: "local-node"
    suspend fun getCurrentNodeName(): String = identityManager?.getNodeName() ?: "You"

    /**
     * Durability-first chat message sending:
     * 1. Inserts MessageEntity with status QUEUED into messageDao
     * 2. Serializes ChatPayload into a DTNPacket
     * 3. Inserts DTNPacket into Room dtn_packets
     * 4. Submits packet to PacketForwardingEngine for wire forwarding
     */
    fun sendMessage(threadId: String, content: String, type: MessageType = MessageType.TEXT) {
        scope.launch {
            val fromNodeId = identityManager?.getDeviceId() ?: "local-node"
            val fromName = identityManager?.getNodeName() ?: "You"
            val messageId = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()

            // 1. Resolve destination
            val thread = threadDao.getById(threadId)
            val destinationNodeId = if (thread != null) {
                if (thread.isGroup || threadId.equals("BROADCAST", ignoreCase = true) || threadId.equals("broadcast", ignoreCase = true)) {
                    "BROADCAST"
                } else {
                    thread.participants.firstOrNull { it != fromNodeId } ?: threadId
                }
            } else {
                if (threadId.equals("broadcast", ignoreCase = true)) "BROADCAST" else threadId
            }

            // 2. Ensure thread exists locally
            if (thread == null && !threadId.equals("BROADCAST", ignoreCase = true) && !threadId.equals("broadcast", ignoreCase = true)) {
                threadDao.insert(
                    ThreadEntity(
                        id = threadId,
                        name = destinationNodeId.take(8),
                        participants = listOf(fromNodeId, destinationNodeId),
                        unread = 0,
                        isGroup = false,
                        createdAt = now
                    )
                )
            }

            // 3. Durability first: Insert local message in QUEUED state
            val newMessage = MessageEntity(
                id = messageId,
                threadId = threadId,
                fromId = fromNodeId,
                fromName = "You",
                content = content,
                type = type,
                timestamp = now,
                status = MessageStatus.QUEUED,
                hops = 0,
                encrypted = false
            )
            messageDao.insert(newMessage)

            // 4. Construct wire payload and DTNPacket
            val chatPayload = ChatPayload(
                messageId = messageId,
                threadId = threadId,
                senderName = fromName,
                content = content,
                messageType = type,
                timestamp = now
            )
            val dtnPacket = DTNPacket(
                packetId = messageId,
                sourceNodeId = fromNodeId,
                destinationNodeId = destinationNodeId,
                messageType = PacketForwardingEngine.MESSAGE_TYPE_CHAT,
                priority = if (type == MessageType.SOS) Priority.SOS else Priority.NORMAL,
                createdAt = now,
                ttl = 86400L,
                hopCount = 0,
                maxHopCount = 10,
                ackRequired = !destinationNodeId.equals("BROADCAST", ignoreCase = true),
                retryCount = 0,
                payload = gson.toJson(chatPayload),
                nonce = UUID.randomUUID().toString(),
                protocolVersion = 1,
                status = PacketStatus.QUEUED
            )

            // 5. Store in dtn_packets and submit to PacketForwardingEngine
            dtnPacketDao?.insert(dtnPacket.toEntity(status = PacketStatus.QUEUED))

            val forwarded = packetForwardingEngine?.submitPacket(dtnPacket) == true
            if (forwarded) {
                messageDao.updateStatus(messageId, MessageStatus.RELAYED)
            }
        }
    }

    fun markRead(threadId: String) {
        scope.launch {
            threadDao.updateUnreadCount(threadId, 0)
        }
    }

    suspend fun getThread(threadId: String): MessageThread? {
        val entity = threadDao.getById(threadId) ?: return null
        val lastMsg = getLastMessage(threadId)
        return entity.toMessageThread(lastMsg)
    }
}

// Extension functions
private fun ThreadEntity.toMessageThread(lastMessage: Message? = null) = MessageThread(
    id = id,
    name = name,
    participants = participants,
    lastMessage = lastMessage,
    unread = unread,
    isGroup = isGroup
)

private fun MessageEntity.toMessage() = Message(
    id = id,
    threadId = threadId,
    fromId = fromId,
    fromName = fromName,
    content = content,
    type = type,
    timestamp = timestamp,
    status = status,
    hops = hops,
    encrypted = encrypted
)
