package com.echonet.app.ui.screens.messages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.echonet.app.data.model.MeshNode
import com.echonet.app.data.repository.MessagesRepository
import com.echonet.app.data.repository.NetworkRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MessagesViewModel @Inject constructor(
    private val messagesRepository: MessagesRepository,
    private val networkRepository: NetworkRepository
) : ViewModel() {
    val threads = messagesRepository.state.map { it.threads }

    val peers: StateFlow<List<MeshNode>> = networkRepository.state
        .map { it.nodes }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val isRescueTeam: StateFlow<Boolean> = networkRepository.state
        .map { it.isRescueTeam }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isCrisisMode: StateFlow<Boolean> = networkRepository.state
        .map { it.mode == com.echonet.app.data.model.NetworkMode.CRISIS }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun openPeerThread(peerId: String, peerName: String, onReady: (String) -> Unit) {
        viewModelScope.launch {
            val id = messagesRepository.openOrCreateDirectThread(peerId, peerName)
            onReady(id)
        }
    }

    fun openBroadcastThread(onReady: (String) -> Unit) {
        viewModelScope.launch {
            val id = messagesRepository.openBroadcastThread()
            onReady(id)
        }
    }

    fun openRescueDispatchThread(onReady: (String) -> Unit) {
        viewModelScope.launch {
            val id = messagesRepository.openRescueDispatchThread()
            onReady(id)
        }
    }
}
