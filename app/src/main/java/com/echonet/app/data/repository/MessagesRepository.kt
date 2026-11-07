package com.echonet.app.data.repository

import com.echonet.app.data.local.db.dao.MessageDao
import com.echonet.app.data.local.db.dao.ThreadDao
import com.echonet.app.data.local.db.entity.MessageEntity
import com.echonet.app.data.local.db.entity.ThreadEntity
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.model.*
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
    private val identityManager: IdentityManager? = null
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val _state = MutableStateFlow(MessagesState())
    val state: StateFlow<MessagesState> = _state.asStateFlow()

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
        val msgs = messageDao.getMessagesByThread(threadId).first()
        return msgs.maxByOrNull { it.timestamp }?.toMessage()
    }

    fun sendMessage(threadId: String, content: String, type: MessageType = MessageType.TEXT) {
        scope.launch {
            val fromNodeId = identityManager?.getDeviceId() ?: "unknown"
            val newMessage = MessageEntity(
                id = UUID.randomUUID().toString(),
                threadId = threadId,
                fromId = fromNodeId,
                fromName = "You",
                content = content,
                type = type,
                status = MessageStatus.SENT,
                encrypted = false
            )
            messageDao.insert(newMessage)
            // In online mode, delivery is handled by Firebase.
            // In offline mode, delivery is handled by DTN relay.
            // For now, mark as SENT. Real status updates come from Phase 4+ mesh.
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
