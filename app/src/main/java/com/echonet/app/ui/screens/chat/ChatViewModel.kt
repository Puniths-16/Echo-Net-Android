package com.echonet.app.ui.screens.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.echonet.app.data.local.db.entity.MessageEntity
import com.echonet.app.data.local.sensors.LocationManager
import com.echonet.app.data.model.Message
import com.echonet.app.data.model.MessageThread
import com.echonet.app.data.model.MessageType
import com.echonet.app.data.repository.MessagesRepository
import com.echonet.app.data.repository.NetworkRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val messagesRepository: MessagesRepository,
    private val networkRepository: NetworkRepository,
    private val locationManager: LocationManager,
    savedStateHandle: SavedStateHandle
) : ViewModel() {
    val threadId: String = checkNotNull(savedStateHandle["threadId"])

    var currentDeviceId: String by mutableStateOf("local-node")
        private set

    val thread: StateFlow<MessageThread?> = messagesRepository.threadFlow(threadId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val messages: Flow<List<Message>> = messagesRepository.messagesFlow(threadId)
        .map { entities -> entities.map { it.toMessage() } }

    val isCrisisMode: StateFlow<Boolean> = networkRepository.state
        .map { it.mode == com.echonet.app.data.model.NetworkMode.CRISIS }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isRescueTeam: StateFlow<Boolean> = networkRepository.state
        .map { it.isRescueTeam }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val _isFetchingLocation = MutableStateFlow(false)
    val isFetchingLocation: StateFlow<Boolean> = _isFetchingLocation.asStateFlow()

    init {
        viewModelScope.launch {
            currentDeviceId = messagesRepository.getCurrentDeviceId()
        }
    }

    fun sendMessage(content: String, type: MessageType = MessageType.TEXT) {
        messagesRepository.sendMessage(threadId, content, type)
    }

    fun sendLocation() {
        if (_isFetchingLocation.value) return
        _isFetchingLocation.value = true
        viewModelScope.launch {
            try {
                val loc = locationManager.getLastKnownLocation()
                if (loc != null) {
                    val content = String.format(
                        Locale.US,
                        "%.5f, %.5f (±%.0fm)",
                        loc.latitude,
                        loc.longitude,
                        loc.accuracy
                    )
                    sendMessage(content, MessageType.LOCATION)
                } else {
                    sendMessage("Location fix unavailable", MessageType.LOCATION)
                }
            } catch (_: SecurityException) {
                sendMessage("Location permission required", MessageType.LOCATION)
            } finally {
                _isFetchingLocation.value = false
            }
        }
    }

    fun markAsRead() {
        messagesRepository.markRead(threadId)
    }
}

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
