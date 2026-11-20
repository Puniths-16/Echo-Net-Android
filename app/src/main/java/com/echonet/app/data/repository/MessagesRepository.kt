package com.echonet.app.data.repository

import com.echonet.app.data.local.db.dao.DTNPacketDao
import com.echonet.app.data.local.db.dao.MessageDao
import com.echonet.app.data.local.db.dao.ThreadDao
import com.echonet.app.data.local.db.entity.MessageEntity
import com.echonet.app.data.local.db.entity.ThreadEntity
import com.echonet.app.data.local.db.entity.toEntity
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.local.identity.ResponderAuthManager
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
    private val packetForwardingEngine: PacketForwardingEngine? = null,
    private val responderAuthManager: ResponderAuthManager? = null
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val _state = MutableStateFlow(MessagesState())
    val state: StateFlow<MessagesState> = _state.asStateFlow()
    private val gson = Gson()

    val threadsFlow: Flow<List<ThreadEntity>> = threadDao.getAllThreads()

    fun messagesFlow(threadId: String): Flow<List<MessageEntity>> = messageDao.getMessagesByThread(threadId)

    fun threadFlow(threadId: String): Flow<MessageThread?> =
        threadDao.getAllThreads().map { threads ->
            threads.firstOrNull { it.id == threadId }?.toMessageThread(null)
        }

    init {
        val responderFlow = responderAuthManager?.session
            ?: MutableStateFlow(com.echonet.app.data.local.identity.ResponderSession())

        scope.launch {
            combine(
                threadDao.getAllThreads(),
                messageDao.getRecentMessages(200),
                responderFlow
            ) { entities, _, session ->
                entities to session.isVerifiedRescueTeam
            }.collect { (entities, isRescueTeam) ->
                val threads = entities.mapNotNull { entity ->
                    if (entity.id == "emergency_sos") return@mapNotNull null
                    val lastMsg = getLastMessage(entity.id)
                    if (isRescueTeam && entity.name.startsWith("SOS:") && (lastMsg == null || lastMsg.type == MessageType.SOS)) {
                        return@mapNotNull null
                    }
                    entity.toMessageThread(lastMsg)
                }
                _state.update {
                    it.copy(
                        threads = threads.sortedByDescending { t -> t.lastMessage?.timestamp ?: 0L }
                    )
                }
            }
        }
    }

    private suspend fun getLastMessage(threadId: String): Message? {
        val msgs = messageDao.getMessagesByThread(threadId).firstOrNull() ?: emptyList()
        return msgs.maxByOrNull { it.timestamp }?.toMessage()
    }

    suspend fun getCurrentDeviceId(): String = identityManager?.getDeviceId() ?: "local-node"
    suspend fun getCurrentNodeName(): String = identityManager?.getNodeName() ?: "You"

    suspend fun openOrCreateDirectThread(peerId: String, peerName: String): String {
        val fromNodeId = getCurrentDeviceId()
        val existing = threadDao.getById(peerId)
        val cleanName = peerName.ifBlank { peerId.take(8) }
        if (existing == null) {
            threadDao.insert(
                ThreadEntity(
                    id = peerId,
                    name = cleanName,
                    participants = listOf(fromNodeId, peerId),
                    unread = 0,
                    isGroup = false,
                    createdAt = System.currentTimeMillis()
                )
            )
        } else if (existing.name != cleanName && cleanName.isNotBlank()) {
            threadDao.insert(existing.copy(name = cleanName))
        }
        return peerId
    }

    suspend fun openBroadcastThread(): String {
        val id = "broadcast"
        val existing = threadDao.getById(id)
        if (existing == null) {
            threadDao.insert(
                ThreadEntity(
                    id = id,
                    name = "Broadcast Mesh",
                    participants = listOf(getCurrentDeviceId(), "BROADCAST"),
                    unread = 0,
                    isGroup = true,
                    createdAt = System.currentTimeMillis()
                )
            )
        }
        return id
    }

    suspend fun openRescueDispatchThread(): String {
        val id = PacketForwardingEngine.THREAD_RESCUE_DISPATCH
        val existing = threadDao.getById(id)
        if (existing == null) {
            threadDao.insert(
                ThreadEntity(
                    id = id,
                    name = "Rescue Team Dispatch",
                    participants = listOf(getCurrentDeviceId(), PacketForwardingEngine.DESTINATION_RESCUE_TEAM),
                    unread = 0,
                    isGroup = false,
                    createdAt = System.currentTimeMillis()
                )
            )
        }
        return id
    }

    suspend fun openOrCreateRescueCitizenThread(citizenId: String, citizenName: String): String {
        val threadId = "${PacketForwardingEngine.RESCUE_CITIZEN_THREAD_PREFIX}$citizenId"
        val existing = threadDao.getById(threadId)
        val label = if (citizenName.startsWith("SOS:") || citizenName.startsWith("Help:")) {
            citizenName
        } else {
            "Help: ${citizenName.ifBlank { citizenId.take(8) }}"
        }
        if (existing == null) {
            threadDao.insert(
                ThreadEntity(
                    id = threadId,
                    name = label,
                    participants = listOf(getCurrentDeviceId(), citizenId),
                    unread = 0,
                    isGroup = false,
                    createdAt = System.currentTimeMillis()
                )
            )
        }
        return threadId
    }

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
            val isResponder = responderAuthManager?.isVerifiedRescueTeam() == true
            val fromName = if (isResponder && threadId.startsWith(PacketForwardingEngine.RESCUE_CITIZEN_THREAD_PREFIX)) {
                responderAuthManager?.currentResponderLabel() ?: (identityManager?.getNodeName() ?: "Rescue")
            } else {
                identityManager?.getNodeName() ?: "You"
            }
            val messageId = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()

            val isBroadcast = threadId.equals("BROADCAST", ignoreCase = true) ||
                threadId.equals("broadcast", ignoreCase = true)
            val isRescueCitizenReply = threadId.startsWith(PacketForwardingEngine.RESCUE_CITIZEN_THREAD_PREFIX)
            val isCitizenToRescue = threadId == PacketForwardingEngine.THREAD_RESCUE_DISPATCH

            val thread = threadDao.getById(threadId)
            val destinationNodeId = when {
                isBroadcast -> "BROADCAST"
                isCitizenToRescue -> PacketForwardingEngine.DESTINATION_RESCUE_TEAM
                isRescueCitizenReply -> threadId.removePrefix(PacketForwardingEngine.RESCUE_CITIZEN_THREAD_PREFIX)
                thread != null -> {
                    if (thread.isGroup) "BROADCAST"
                    else thread.participants.firstOrNull { it != fromNodeId } ?: threadId
                }
                else -> threadId
            }

            if (thread == null) {
                val threadName = when {
                    isBroadcast -> "Broadcast Mesh"
                    isCitizenToRescue -> "Rescue Team Dispatch"
                    isRescueCitizenReply -> "Help: ${destinationNodeId.take(8)}"
                    else -> destinationNodeId.take(8)
                }
                threadDao.insert(
                    ThreadEntity(
                        id = threadId,
                        name = threadName,
                        participants = listOf(fromNodeId, destinationNodeId),
                        unread = 0,
                        isGroup = isBroadcast,
                        createdAt = now
                    )
                )
            }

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

            // When a responder replies inside rescue_citizen_<id>, tag wire threadId as rescue_dispatch
            // so the Citizen phone opens it inside its dedicated Rescue Dispatch conversation.
            val wireThreadId = if (isRescueCitizenReply) {
                PacketForwardingEngine.THREAD_RESCUE_DISPATCH
            } else {
                threadId
            }

            val chatPayload = ChatPayload(
                messageId = messageId,
                threadId = wireThreadId,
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
                priority = when {
                    type == MessageType.SOS || isCitizenToRescue || isRescueCitizenReply -> Priority.SOS
                    else -> Priority.NORMAL
                },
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
