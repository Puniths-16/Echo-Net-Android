package com.echonet.app.ui.screens.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.echonet.app.data.local.db.entity.MessageEntity
import com.echonet.app.data.model.Message
import com.echonet.app.data.model.MessageThread
import com.echonet.app.data.model.MessageType
import com.echonet.app.data.model.MessageStatus
import com.echonet.app.data.repository.MessagesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

import com.echonet.app.data.local.sensors.LocationManager
import java.util.Locale

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val messagesRepository: MessagesRepository,
    private val locationManager: LocationManager,
    savedStateHandle: SavedStateHandle
) : ViewModel() {
    private val threadId: String = checkNotNull(savedStateHandle["threadId"])

    var currentDeviceId: String by mutableStateOf("local-node")
        private set

    private val _thread = MutableStateFlow<MessageThread?>(null)
    val thread: StateFlow<MessageThread?> = _thread.asStateFlow()

    // BUG FIX: Read messages directly from Room via messagesFlow() instead of
    // the unpopulated state map. This is why messages weren't rendering in ChatScreen.
    val messages: Flow<List<Message>> = messagesRepository.messagesFlow(threadId)
        .map { entities -> entities.map { it.toMessage() } }

    init {
        viewModelScope.launch {
            currentDeviceId = messagesRepository.getCurrentDeviceId()
            _thread.value = messagesRepository.getThread(threadId)
        }
    }

    fun sendMessage(content: String, type: MessageType = MessageType.TEXT) {
        messagesRepository.sendMessage(threadId, content, type)
    }

    private val _isFetchingLocation = MutableStateFlow(false)
    val isFetchingLocation: StateFlow<Boolean> = _isFetchingLocation.asStateFlow()

    fun sendLocation() {
        if (_isFetchingLocation.value) return
        _isFetchingLocation.value = true
        viewModelScope.launch {
            try {
                val loc = locationManager.getLastKnownLocation()
                if (loc != null) {
                    val content = String.format(Locale.US, "%.4f°N, %.4f°W", loc.latitude, Math.abs(loc.longitude))
                    sendMessage(content, MessageType.LOCATION)
                } else {
                    sendMessage("Location unavailable", MessageType.LOCATION)
                }
            } catch (e: SecurityException) {
                sendMessage("Location permission denied", MessageType.LOCATION)
            } finally {
                _isFetchingLocation.value = false
            }
        }
    }

    fun markAsRead() {
        messagesRepository.markRead(threadId)
    }
}

// Extension: convert Room entity to domain model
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
