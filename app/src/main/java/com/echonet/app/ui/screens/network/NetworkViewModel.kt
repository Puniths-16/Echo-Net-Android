package com.echonet.app.ui.screens.network

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.echonet.app.data.local.db.dao.ForwardingEventDao
import com.echonet.app.data.local.db.entity.ForwardingEventEntity
import com.echonet.app.data.model.NetworkMode
import com.echonet.app.data.repository.MessagesRepository
import com.echonet.app.data.repository.NetworkRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class NetworkViewModel @Inject constructor(
    private val networkRepository: NetworkRepository,
    private val forwardingEventDao: ForwardingEventDao,
    private val messagesRepository: MessagesRepository
) : ViewModel() {

    val state = networkRepository.state
    val forwardingEvents: Flow<List<ForwardingEventEntity>> = forwardingEventDao.getAllEvents()

    fun switchMode(mode: NetworkMode) {
        networkRepository.switchMode(mode)
    }

    fun scanForNodes(): Boolean {
        return networkRepository.scanForNodes()
    }

    fun stopScanning() {
        networkRepository.stopScanning()
    }

    fun connectToPeer(peerAddressOrNodeId: String): Boolean {
        return networkRepository.connectToPeer(peerAddressOrNodeId)
    }

    fun disconnectPeer() {
        networkRepository.disconnectPeer()
    }

    fun clearQueue() {
        networkRepository.clearQueue()
    }

    fun openPeerChat(peerId: String, peerName: String, onReady: (String) -> Unit) {
        viewModelScope.launch {
            val threadId = messagesRepository.openOrCreateDirectThread(peerId, peerName)
            onReady(threadId)
        }
    }
}
