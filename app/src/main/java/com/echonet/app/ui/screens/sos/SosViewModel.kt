package com.echonet.app.ui.screens.sos

import androidx.lifecycle.ViewModel
import com.echonet.app.data.model.Priority
import com.echonet.app.data.repository.NetworkRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject

@HiltViewModel
class SosViewModel @Inject constructor(
    private val networkRepository: NetworkRepository
) : ViewModel() {
    private val _isBroadcasting = MutableStateFlow(false)
    val isBroadcasting = _isBroadcasting.asStateFlow()
    
    private val _packetsSent = MutableStateFlow(0)
    val packetsSent = _packetsSent.asStateFlow()

    val networkState = networkRepository.state

    fun broadcastSos(categoryName: String) {
        _isBroadcasting.update { true }
        _packetsSent.update { it + 1 }
        networkRepository.sendPacket(
            destination = "BROADCAST",
            payload = "SOS: $categoryName",
            priority = Priority.SOS
        )
    }

    fun cancelSos() {
        _isBroadcasting.update { false }
    }

    fun sendQuickAction(action: String, priority: Priority) {
        networkRepository.sendPacket("BROADCAST", action, priority)
    }
}
